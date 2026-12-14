import { useCallback, useEffect, useState } from "react";
import { loadStripe } from "@stripe/stripe-js";
import { Elements } from "@stripe/react-stripe-js";
import {
  getPublicTransfer,
  refreshTransferQuote,
  startTransferPayment,
  STRIPE_PUBLISHABLE_KEY,
  verifyTransfer,
} from "../api/paymentApi";
import PaymentForm from "../components/PaymentForm";
import QrShareCard from "../components/QrShareCard";
import {
  corridorLabel,
  formatMinorAmount,
  formatRate,
  formatTimestamp,
  statusMeta,
} from "../utils/currency";

const stripePromise = STRIPE_PUBLISHABLE_KEY ? loadStripe(STRIPE_PUBLISHABLE_KEY) : null;

export default function TrackTransferPage({
  transferId,
  shouldVerifyOnLoad,
  shouldOpenPayOnLoad = false,
  onSelectTransferId,
  onStartNew,
}) {
  const [lookupInput, setLookupInput] = useState(transferId || "");
  const [transfer, setTransfer] = useState(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [checkoutSecret, setCheckoutSecret] = useState("");
  const [actionBusy, setActionBusy] = useState(false);

  const loadTransfer = useCallback(async (id, verifyFirst = false, autoOpenPay = false) => {
    if (!id) {
      return;
    }
    setLoading(true);
    setError("");
    setCheckoutSecret("");
    try {
      const data = verifyFirst ? await verifyTransfer(id) : await getPublicTransfer(id);
      setTransfer(data);
      if (
        autoOpenPay &&
        (data.status === "AWAITING_PAYMENT" || data.status === "PAYMENT_PROCESSING")
      ) {
        const pay = await startTransferPayment(data.id);
        setCheckoutSecret(pay.clientSecret);
      }
    } catch (err) {
      setTransfer(null);
      setError(err.message || "Transfer not found.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    setLookupInput(transferId || "");
    if (transferId) {
      loadTransfer(transferId, shouldVerifyOnLoad, shouldOpenPayOnLoad);
    }
  }, [transferId, shouldVerifyOnLoad, shouldOpenPayOnLoad, loadTransfer]);

  async function handleVerifyNow() {
    if (!transfer?.id || actionBusy) {
      return;
    }
    setActionBusy(true);
    setError("");
    try {
      const verified = await verifyTransfer(transfer.id);
      setTransfer(verified);
    } catch (err) {
      setError(err.message || "Could not verify payment status.");
    } finally {
      setActionBusy(false);
    }
  }

  async function handleRefreshQuote() {
    if (!transfer?.id || actionBusy) {
      return;
    }
    setActionBusy(true);
    setError("");
    try {
      const updated = await refreshTransferQuote(transfer.id);
      setTransfer(updated);
    } catch (err) {
      setError(err.message || "Unable to refresh FX quote.");
    } finally {
      setActionBusy(false);
    }
  }

  async function handleResumeCheckout() {
    if (!transfer?.id || actionBusy) {
      return;
    }
    setActionBusy(true);
    setError("");
    try {
      const pay = await startTransferPayment(transfer.id);
      setCheckoutSecret(pay.clientSecret);
    } catch (err) {
      setError(err.message || "Could not resume Stripe checkout.");
    } finally {
      setActionBusy(false);
    }
  }

  function handleLookupSubmit(event) {
    event.preventDefault();
    const cleaned = lookupInput.trim();
    if (cleaned) {
      onSelectTransferId(cleaned);
    }
  }

  const meta = statusMeta(transfer?.status);
  const isCompleted =
    transfer?.status === "PAYOUT_COMPLETED" ||
    transfer?.status === "FUNDS_COLLECTED" ||
    transfer?.status === "PARTIALLY_REFUNDED" ||
    transfer?.status === "REFUNDED";

  const isUpiPaid = transfer?.paymentMethod === "UPI";
  const isDomestic = transfer?.corridorType === "INDIA_DOMESTIC_UPI";

  const stages = transfer
    ? [
        {
          title: isDomestic ? "UPI order locked" : "FX rate & quote locked",
          detail: `${corridorLabel(transfer.corridorType)} · ${formatTimestamp(transfer.createdAt)}`,
          done: true,
        },
        {
          title: isUpiPaid
            ? "Authorized via 4-digit UPI PIN"
            : isCompleted
              ? "Card authorized with Stripe"
              : transfer.status === "PAYMENT_PROCESSING"
                ? "Stripe checkout open — enter card details below"
                : "Authorization required",
          detail: isCompleted
            ? isUpiPaid
              ? `UPI Reference: ${transfer.upiTransactionRef}`
              : "Card payment succeeded on Stripe"
            : transfer.status === "PAYMENT_PROCESSING"
              ? "Click 'Pay by card (Stripe)' and submit test card 4242 4242 4242 4242"
              : transfer.status === "EXPIRED"
                ? "15-minute lock expired before authorization"
                : transfer.status === "CANCELLED"
                  ? "Cancelled before payment"
                  : "Waiting for sender authorization",
          done: isCompleted,
        },
        {
          title: isUpiPaid ? "Sender bank debited" : "Source funds settled with Stripe",
          detail: isCompleted
            ? `${formatMinorAmount(transfer.sendAmountMinor, transfer.sourceCurrency)} collected · Fee ${formatMinorAmount(transfer.feeMinor, transfer.sourceCurrency)}`
            : "Pending authorization",
          done: isCompleted,
        },
        {
          title:
            transfer.recipientDeliveryRail === "UPI"
              ? "Delivered to Receiver UPI ID"
              : "Dispatched to Receiver Bank Account",
          detail: isCompleted
            ? `${formatMinorAmount(transfer.receiveAmountMinor, transfer.targetCurrency)} -> ${
                transfer.recipientDeliveryRail === "UPI"
                  ? transfer.recipientUpiId
                  : `${transfer.recipientBankName} ${transfer.recipientBankRefMasked}`
              }`
            : `Destination: ${transfer.recipientCountry}`,
          done: isCompleted,
        },
      ]
    : [];

  return (
    <div className="tracker-shell">
      <form className="lookup-bar no-print" onSubmit={handleLookupSubmit}>
        <input
          type="text"
          className="wise-input mono"
          placeholder="Enter Transfer ID (e.g. trf_...)"
          value={lookupInput}
          onChange={(e) => setLookupInput(e.target.value)}
        />
        <button type="submit" className="btn-wise-secondary">
          Track transfer
        </button>
        <button type="button" className="btn-wise-primary" onClick={onStartNew}>
          New transfer
        </button>
      </form>

      {loading && <div className="wise-card">Loading transfer status...</div>}

      {error && (
        <div className="alert alert-danger" role="alert">
          {error}
        </div>
      )}

      {!loading && !transfer && !error && (
        <div className="wise-card">
          <h2>Track a UPI or international transfer</h2>
          <p className="muted-copy">
            Enter a transfer ID above (for example <span className="mono">trf_...</span>) or complete a payment to generate a shareable QR tracking link.
          </p>
        </div>
      )}

      {transfer && (
        <div className="tracker-grid">
          <div className="wise-card">
            <div className="card-header row-between">
              <div>
                <span className="eyebrow mono">
                  {transfer.id} · {corridorLabel(transfer.corridorType)}
                </span>
                <h1>
                  {formatMinorAmount(transfer.sendAmountMinor, transfer.sourceCurrency)} →{" "}
                  {formatMinorAmount(transfer.receiveAmountMinor, transfer.targetCurrency)}
                </h1>
                <p className="muted-copy">
                  From <strong>{transfer.senderName}</strong> ({transfer.senderCountry}
                  {transfer.senderUpiId ? ` · ${transfer.senderUpiId}` : ""}) to{" "}
                  <strong>{transfer.recipientName}</strong> ({transfer.recipientCountry})
                </p>
              </div>
              <span className={`status-pill tone-${meta.tone}`}>{meta.label}</span>
            </div>

            {transfer.lastError && (
              <div className="alert alert-danger">Last card attempt: {transfer.lastError}</div>
            )}

            <div className="timeline">
              {stages.map((stage, index) => (
                <div key={stage.title} className={`timeline-step ${stage.done ? "done" : ""}`}>
                  <div className="timeline-marker">{stage.done ? "✓" : index + 1}</div>
                  <div>
                    <div className="timeline-title">{stage.title}</div>
                    <div className="timeline-detail">{stage.detail}</div>
                  </div>
                </div>
              ))}
            </div>

            {!isDomestic && (
              <div className="honest-note">
                {isUpiPaid
                  ? `UPI authorization (${transfer.upiTransactionRef}) debited INR; foreign payout is simulated in our double-entry ledger.`
                  : `Stripe Test Mode collects the inbound card payment in ${transfer.sourceCurrency.toUpperCase()}; final payout is simulated in our double-entry ledger.`}
              </div>
            )}

            <div className="btn-row no-print">
              <button
                type="button"
                className="btn-wise-secondary"
                disabled={actionBusy}
                onClick={handleVerifyNow}
              >
                {actionBusy ? "Checking..." : "Sync status"}
              </button>

              {(transfer.status === "AWAITING_PAYMENT" || transfer.status === "PAYMENT_PROCESSING") &&
                !checkoutSecret && (
                  <button
                    type="button"
                    className="btn-wise-primary"
                    disabled={actionBusy}
                    onClick={handleResumeCheckout}
                  >
                    Pay by card (Stripe)
                  </button>
                )}

              {transfer.status === "EXPIRED" && (
                <button
                  type="button"
                  className="btn-wise-primary"
                  disabled={actionBusy}
                  onClick={handleRefreshQuote}
                >
                  Refresh FX quote
                </button>
              )}

              <button type="button" className="btn-wise-secondary" onClick={() => window.print()}>
                Print receipt
              </button>
            </div>

            {checkoutSecret && stripePromise && (
              <div className="stripe-panel no-print">
                <div className="honest-note" style={{ marginBottom: 14 }}>
                  <strong>Stripe Test Card:</strong>{" "}
                  <span className="mono">4242 4242 4242 4242</span> · Expiry: any future{" "}
                  <span className="mono">MM/YY</span> · CVC: <span className="mono">424</span>
                </div>
                <Elements stripe={stripePromise} options={{ clientSecret: checkoutSecret }}>
                  <PaymentForm
                    transferId={transfer.id}
                    sendAmountMinor={transfer.sendAmountMinor}
                    sourceCurrency={transfer.sourceCurrency}
                    onSuccess={() => loadTransfer(transfer.id, true)}
                  />
                </Elements>
              </div>
            )}
          </div>

          <div className="tracker-side">
            <div className="wise-card">
              <h3>Transfer Receipt</h3>
              <div className="summary-sheet compact">
                <div className="summary-row">
                  <span>Transfer ID</span>
                  <span className="mono">{transfer.id}</span>
                </div>
                <div className="summary-row">
                  <span>Corridor</span>
                  <span>{corridorLabel(transfer.corridorType)}</span>
                </div>
                <div className="summary-row">
                  <span>Payment Method</span>
                  <span className="mono">{transfer.paymentMethod || "Pending"}</span>
                </div>
                {transfer.upiTransactionRef && (
                  <div className="summary-row">
                    <span>UTR Reference</span>
                    <span className="mono">{transfer.upiTransactionRef}</span>
                  </div>
                )}
                <div className="summary-row">
                  <span>Receiver Account / UPI</span>
                  <span className="mono">
                    {transfer.recipientDeliveryRail === "UPI"
                      ? transfer.recipientUpiId
                      : `${transfer.recipientBankName} ${transfer.recipientBankRefMasked}`}
                  </span>
                </div>
                <div className="summary-row">
                  <span>Sent</span>
                  <strong className="num">
                    {formatMinorAmount(transfer.sendAmountMinor, transfer.sourceCurrency)}
                  </strong>
                </div>
                <div className="summary-row muted">
                  <span>Gateway fee</span>
                  <span className="num">
                    {formatMinorAmount(transfer.feeMinor, transfer.sourceCurrency)}
                  </span>
                </div>
                {!isDomestic && (
                  <div className="summary-row muted">
                    <span>FX rate</span>
                    <span className="num">
                      {formatRate(transfer.fxRate, transfer.sourceCurrency, transfer.targetCurrency)}
                    </span>
                  </div>
                )}
                <div className="summary-row highlight">
                  <span>Recipient gets</span>
                  <strong className="num">
                    {formatMinorAmount(transfer.receiveAmountMinor, transfer.targetCurrency)}
                  </strong>
                </div>
              </div>
            </div>

            <div className="wise-card no-print">
              <QrShareCard transferId={transfer.id} />
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
