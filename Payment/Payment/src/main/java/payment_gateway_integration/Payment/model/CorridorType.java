package payment_gateway_integration.Payment.model;

/**
 * The three supported payment corridors of the gateway:
 * - INDIA_DOMESTIC_UPI: India -> India (INR -> INR, free UPI transfer with PIN)
 * - INDIA_TO_INTERNATIONAL: India -> abroad (UPI/Card funded, receiver needs Bank details outside India/Singapore)
 * - INTERNATIONAL_TO_INDIA: Abroad -> India (Stripe Card/foreign bank funded, receiver gets INR via UPI or Bank)
 */
public enum CorridorType {
    INDIA_DOMESTIC_UPI,
    INDIA_TO_INTERNATIONAL,
    INTERNATIONAL_TO_INDIA
}
