import { formatMinorAmount, formatTimestamp } from "../utils/currency";

const ENTRY_LABELS = {
  TRANSFER_CREATED: "Transfer quote locked",
  QUOTE_REFRESHED: "FX quote refreshed",
  PAYMENT_STARTED: "Stripe PaymentIntent created",
  SOURCE_CAPTURED: "Source funds collected",
  FEE_CHARGED: "Gateway & FX fee",
  FX_CONVERTED: "FX converted at locked rate",
  PAYOUT_DISPATCHED: "Simulated payout dispatched",
  PAYMENT_FAILED: "Payment failed",
  REFUND_ISSUED: "Refund issued",
  TRANSFER_CANCELLED: "Transfer cancelled",
};

export default function LedgerList({ entries = [] }) {
  if (!entries.length) {
    return <p className="muted-copy">No ledger entries recorded yet.</p>;
  }

  return (
    <div className="ledger-list">
      {entries.map((entry) => {
        const signed = entry.signedAmountMinor ?? 0;
        const isInfoOnly =
          entry.type === "TRANSFER_CREATED" ||
          entry.type === "QUOTE_REFRESHED" ||
          entry.type === "PAYMENT_STARTED";
        const amountClass = isInfoOnly
          ? "ledger-amount neutral"
          : signed > 0
            ? "ledger-amount credit"
            : signed < 0
              ? "ledger-amount debit"
              : "ledger-amount neutral";
        const prefix = !isInfoOnly && signed > 0 ? "+" : "";

        return (
          <div key={entry.id} className="ledger-row">
            <div className="ledger-main">
              <div className="ledger-top">
                <span className="ledger-title">{ENTRY_LABELS[entry.type] || entry.type}</span>
                <span className="ledger-time">{formatTimestamp(entry.createdAt)}</span>
              </div>
              <p className="ledger-note">{entry.note}</p>
              {entry.stripeReference && (
                <span className="ref-pill mono">{entry.stripeReference}</span>
              )}
            </div>
            <div className={`${amountClass} num`}>
              {signed === 0 ? "—" : `${prefix}${formatMinorAmount(signed, entry.currency)}`}
            </div>
          </div>
        );
      })}
    </div>
  );
}
