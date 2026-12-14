package payment_gateway_integration.Payment.model;

/** Multi-currency double-entry audit events recorded for every transfer. */
public enum LedgerEntryType {
    TRANSFER_CREATED,
    QUOTE_REFRESHED,
    PAYMENT_STARTED,
    SOURCE_CAPTURED,
    FEE_CHARGED,
    FX_CONVERTED,
    PAYOUT_DISPATCHED,
    PAYMENT_FAILED,
    REFUND_ISSUED,
    TRANSFER_CANCELLED
}
