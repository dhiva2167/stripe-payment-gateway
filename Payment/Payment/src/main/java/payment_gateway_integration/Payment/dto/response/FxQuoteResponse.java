package payment_gateway_integration.Payment.dto.response;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Live FX breakdown showing transparent gateway fee, mid-market rate, and 15-minute lock expiry.
 */
public record FxQuoteResponse(
        String sourceCurrency,
        String targetCurrency,
        long sendAmountMinor,
        long feeMinor,
        long convertedSourceMinor,
        long receiveAmountMinor,
        BigDecimal fxRate,
        Instant expiresAt
) {
}
