package payment_gateway_integration.Payment.service;

import com.stripe.exception.StripeException;
import com.stripe.model.Refund;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import payment_gateway_integration.Payment.client.StripeGatewayClient;
import payment_gateway_integration.Payment.dto.request.RefundRequest;
import payment_gateway_integration.Payment.dto.response.TransferDetailsResponse;
import payment_gateway_integration.Payment.exception.ConflictException;
import payment_gateway_integration.Payment.exception.ResourceNotFoundException;
import payment_gateway_integration.Payment.model.LedgerEntry;
import payment_gateway_integration.Payment.model.LedgerEntryType;
import payment_gateway_integration.Payment.model.TransferOrder;
import payment_gateway_integration.Payment.model.TransferStatus;
import payment_gateway_integration.Payment.repository.LedgerEntryRepository;
import payment_gateway_integration.Payment.repository.TransferOrderRepository;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Handles partial and full refunds in sourceCurrency using MongoDB @Version optimistic locking.
 * Why: Reserve the refund amount in MongoDB BEFORE calling Stripe so two concurrent clicks
 * cannot double-refund the same collected transfer.
 */
@Service
public class RefundService {

    private static final Set<TransferStatus> REFUNDABLE_STATUSES = EnumSet.of(
            TransferStatus.FUNDS_COLLECTED,
            TransferStatus.PAYOUT_COMPLETED,
            TransferStatus.PARTIALLY_REFUNDED
    );

    private final TransferOrderRepository transferRepository;
    private final LedgerEntryRepository ledgerRepository;
    private final StripeGatewayClient stripeClient;

    public RefundService(
            TransferOrderRepository transferRepository,
            LedgerEntryRepository ledgerRepository,
            StripeGatewayClient stripeClient
    ) {
        this.transferRepository = transferRepository;
        this.ledgerRepository = ledgerRepository;
        this.stripeClient = stripeClient;
    }

    public TransferDetailsResponse refundTransfer(String transferId, RefundRequest request) throws StripeException {
        TransferOrder order = transferRepository.findById(transferId)
                .orElseThrow(() -> new ResourceNotFoundException("Transfer not found: " + transferId));

        if (!REFUNDABLE_STATUSES.contains(order.getStatus())) {
            throw new ConflictException("Refunds are only allowed after source funds are collected (status: "
                    + order.getStatus() + ")");
        }
        if (order.getStripePaymentIntentId() == null) {
            if ("UPI".equalsIgnoreCase(order.getPaymentMethod())) {
                throw new ConflictException(
                        "Transfer settled via UPI (" + order.getUpiTransactionRef() + "); Stripe refunds apply to card payments."
                );
            }
            throw new ConflictException("Transfer has no Stripe PaymentIntent to refund");
        }

        long amountMinor = request.amountMinor();
        long remaining = order.remainingRefundableMinor();
        if (amountMinor > remaining) {
            throw new ConflictException(
                    "Refund amount (" + amountMinor + ") exceeds remaining refundable balance (" + remaining + ")"
            );
        }

        long previousRefunded = order.getRefundedSourceMinor();
        TransferStatus previousStatus = order.getStatus();

        order.setRefundedSourceMinor(previousRefunded + amountMinor);
        order.setStatus(order.remainingRefundableMinor() == 0
                ? TransferStatus.REFUNDED
                : TransferStatus.PARTIALLY_REFUNDED);
        order.setUpdatedAt(Instant.now());

        TransferOrder reserved;
        try {
            reserved = transferRepository.save(order);
        } catch (OptimisticLockingFailureException conflict) {
            throw new ConflictException("Concurrent refund detected for transfer " + transferId + "; retry safely.");
        }

        String reason = (request.reason() != null && !request.reason().isBlank())
                ? request.reason().trim()
                : "Requested by operator";
        String stripeIdempotencyKey = "refund_" + transferId + "_v" + reserved.getVersion() + "_" + UUID.randomUUID();

        Refund stripeRefund;
        try {
            stripeRefund = stripeClient.createRefund(
                    reserved.getStripePaymentIntentId(),
                    amountMinor,
                    reason,
                    stripeIdempotencyKey
            );
        } catch (StripeException ex) {
            // Roll back reservation if Stripe rejected the refund call.
            TransferOrder rollbackTarget = transferRepository.findById(transferId).orElse(reserved);
            rollbackTarget.setRefundedSourceMinor(previousRefunded);
            rollbackTarget.setStatus(previousStatus);
            rollbackTarget.setUpdatedAt(Instant.now());
            transferRepository.save(rollbackTarget);
            throw ex;
        }

        ledgerRepository.save(new LedgerEntry(
                reserved.getId(),
                LedgerEntryType.REFUND_ISSUED,
                -amountMinor,
                reserved.getSourceCurrency(),
                stripeRefund.getId(),
                "Refund issued in " + reserved.getSourceCurrency().toUpperCase() + ": " + reason
        ));

        List<LedgerEntry> ledger = ledgerRepository.findByTransferIdOrderByCreatedAtAsc(transferId);
        return TransferDetailsResponse.from(reserved, ledger);
    }

    public TransferOrder syncRefundFromWebhook(TransferOrder order, long totalRefundedMinor, String chargeId) {
        if (totalRefundedMinor <= order.getRefundedSourceMinor()) {
            return order;
        }
        long clampedTotal = Math.min(totalRefundedMinor, order.getSendAmountMinor());
        long delta = clampedTotal - order.getRefundedSourceMinor();
        if (delta <= 0) {
            return order;
        }

        order.setRefundedSourceMinor(clampedTotal);
        order.setStatus(order.remainingRefundableMinor() == 0
                ? TransferStatus.REFUNDED
                : TransferStatus.PARTIALLY_REFUNDED);
        order.setUpdatedAt(Instant.now());
        TransferOrder saved = transferRepository.save(order);

        if (!ledgerRepository.existsByTransferIdAndTypeAndStripeReference(
                saved.getId(), LedgerEntryType.REFUND_ISSUED, chargeId)) {
            ledgerRepository.save(new LedgerEntry(
                    saved.getId(),
                    LedgerEntryType.REFUND_ISSUED,
                    -delta,
                    saved.getSourceCurrency(),
                    chargeId,
                    "Refund reconciled from Stripe charge.refunded webhook"
            ));
        }
        return saved;
    }
}
