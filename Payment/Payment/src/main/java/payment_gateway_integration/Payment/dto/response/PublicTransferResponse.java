package payment_gateway_integration.Payment.dto.response;

import payment_gateway_integration.Payment.model.CorridorType;
import payment_gateway_integration.Payment.model.TransferOrder;
import payment_gateway_integration.Payment.model.TransferStatus;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Safe public tracking view of a transfer (excludes Stripe clientSecret and unmasked account numbers).
 */
public record PublicTransferResponse(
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
        TransferStatus status,
        String lastError,
        Instant createdAt,
        boolean idempotentReplay
) {
    public static PublicTransferResponse from(TransferOrder order, boolean idempotentReplay) {
        return new PublicTransferResponse(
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
                order.getStatus(),
                order.getLastError(),
                order.getCreatedAt(),
                idempotentReplay
        );
    }
}
