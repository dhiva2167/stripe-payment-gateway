package payment_gateway_integration.Payment.exception;

/**
 * Thrown when an action conflicts with the current state—for example,
 * paying an already paid link, over-refunding, or reusing an Idempotency-Key
 * with different details.
 */
public class ConflictException extends RuntimeException {
    public ConflictException(String message) {
        super(message);
    }
}
