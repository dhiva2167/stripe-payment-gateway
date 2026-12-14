package payment_gateway_integration.Payment.dto.response;

import java.time.Instant;

/**
 * Response returned when starting or resuming Stripe Checkout Elements for a transfer.
 */
public record StartPaymentResponse(
        String transferId,
        String clientSecret,
        long sendAmountMinor,
        String sourceCurrency,
        long receiveAmountMinor,
        String targetCurrency,
        String recipientName,
        Instant quoteExpiresAt,
        boolean reusedExistingIntent
) {
}
