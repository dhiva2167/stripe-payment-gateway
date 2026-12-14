package payment_gateway_integration.Payment.dto.response;

import payment_gateway_integration.Payment.model.CorridorType;
import payment_gateway_integration.Payment.model.LedgerEntry;
import payment_gateway_integration.Payment.model.TransferOrder;
import payment_gateway_integration.Payment.model.TransferStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Full operator inspection payload including Stripe ID, UTR, optimistic lock version, and ledger.
 */
public record TransferDetailsResponse(
        String id,
        String senderUserId,
        String senderName,
        String senderCountry,
        String senderUpiId,
        CorridorType corridorType,
        String paymentMethod,
        String recipientName,
        String recipientCountry,
        String recipientDeliveryRail,
        String recipientBankName,
        String recipientBankRefMasked,
        String recipientRoutingCode,
        String recipientUpiId,
        String upiTransactionRef,
        String purpose,
        String sourceCurrency,
        String targetCurrency,
        long sendAmountMinor,
        long feeMinor,
        long convertedSourceMinor,
        long receiveAmountMinor,
        BigDecimal fxRate,
        Instant quoteExpiresAt,
        long refundedSourceMinor,
        long remainingRefundableMinor,
        TransferStatus status,
        String stripePaymentIntentId,
        String lastError,
        Long version,
        Instant createdAt,
        Instant updatedAt,
        List<LedgerEntry> ledger
) {
    public static TransferDetailsResponse from(TransferOrder order, List<LedgerEntry> ledger) {
        return new TransferDetailsResponse(
                order.getId(),
                order.getSenderUserId(),
                order.getSenderName(),
                order.getSenderCountry(),
                order.getSenderUpiId(),
                order.getCorridorType(),
                order.getPaymentMethod(),
                order.getRecipientName(),
                order.getRecipientCountry(),
                order.getRecipientDeliveryRail(),
                order.getRecipientBankName(),
                order.getRecipientBankRefMasked(),
                order.getRecipientRoutingCode(),
                order.getRecipientUpiId(),
                order.getUpiTransactionRef(),
                order.getPurpose(),
                order.getSourceCurrency(),
                order.getTargetCurrency(),
                order.getSendAmountMinor(),
                order.getFeeMinor(),
                order.getConvertedSourceMinor(),
                order.getReceiveAmountMinor(),
                order.getFxRate(),
                order.getQuoteExpiresAt(),
                order.getRefundedSourceMinor(),
                order.remainingRefundableMinor(),
                order.getStatus(),
                order.getStripePaymentIntentId(),
                order.getLastError(),
                order.getVersion(),
                order.getCreatedAt(),
                order.getUpdatedAt(),
                ledger
        );
    }
}
