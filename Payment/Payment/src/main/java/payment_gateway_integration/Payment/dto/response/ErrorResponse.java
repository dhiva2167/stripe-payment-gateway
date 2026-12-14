package payment_gateway_integration.Payment.dto.response;

import java.time.Instant;

/**
 * Standard JSON error body returned by GlobalExceptionHandler.
 */
public record ErrorResponse(
        String code,
        String message,
        Instant timestamp
) {
    public ErrorResponse(String code, String message) {
        this(code, message, Instant.now());
    }
}
