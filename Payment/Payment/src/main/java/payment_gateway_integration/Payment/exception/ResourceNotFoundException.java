package payment_gateway_integration.Payment.exception;

/** Thrown when a requested Payment Link does not exist in MongoDB. */
public class ResourceNotFoundException extends RuntimeException {
    public ResourceNotFoundException(String message) {
        super(message);
    }
}
