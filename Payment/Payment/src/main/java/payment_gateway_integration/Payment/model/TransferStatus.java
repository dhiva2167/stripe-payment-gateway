package payment_gateway_integration.Payment.model;

/** Lifecycle statuses of a cross-border international transfer. */
public enum TransferStatus {
    AWAITING_PAYMENT,    // FX quote locked for 15 minutes, waiting for Stripe checkout
    PAYMENT_PROCESSING,  // Stripe PaymentIntent initialized
    FUNDS_COLLECTED,     // Source currency captured by Stripe
    PAYOUT_COMPLETED,    // FX converted & destination payout dispatched
    PARTIALLY_REFUNDED,  // Partial refund issued in source currency
    REFUNDED,            // Full refund issued in source currency
    EXPIRED,             // 15-minute FX quote expired before payment
    CANCELLED            // Cancelled before payment
}
