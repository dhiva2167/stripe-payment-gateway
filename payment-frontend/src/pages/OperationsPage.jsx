import { useCallback, useEffect, useState } from "react";
import {
  getDashboard,
  getHealth,
  getTransferDetails,
  refundTransfer,
  syncTransfer,
  testForgedWebhookSignature,
} from "../api/paymentApi";
import LedgerList from "../components/LedgerList";
import {
  corridorLabel,
  formatMinorAmount,
  formatRate,
  formatTimestamp,
  majorToMinorUnits,
  minorToMajorInput,
  statusMeta,
} from "../utils/currency";

export default function OperationsPage({ onOpenTracker }) {
  const [dashboard, setDashboard] = useState(null);
  const [health, setHealth] = useState(null);
  const [selectedId, setSelectedId] = useState(
    () => sessionStorage.getItem("wiseflow_ops_selected_id") || ""
  );
  const [selectedDetails, setSelectedDetails] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  const [refundMajorInput, setRefundMajorInput] = useState("");
  const [refundReason, setRefundReason] = useState("Requested by customer");
  const [actionBusy, setActionBusy] = useState(false);
  const [actionFeedback, setActionFeedback] = useState("");
  const [webhookNotice, setWebhookNotice] = useState("");

  const loadInspector = useCallback(async (transferId) => {
    if (!transferId) {
      setSelectedDetails(null);
      return;
    }
    try {
      const detail = await getTransferDetails(transferId);
      setSelectedDetails(detail);
      setRefundMajorInput(
        detail.remainingRefundableMinor > 0
          ? minorToMajorInput(detail.remainingRefundableMinor, detail.sourceCurrency)
          : ""
      );
    } catch (err) {
      setError(err.message || "Could not load transfer details.");
    }
  }, []);

  const refreshAll = useCallback(
    async (preferredId) => {
      setLoading(true);
      setError("");
      try {
        const [dashData, healthData] = await Promise.all([getDashboard(), getHealth()]);
        setDashboard(dashData);
        setHealth(healthData);

        const targetId = preferredId || selectedId || dashData.transfers?.[0]?.id || "";
        if (targetId) {
          setSelectedId(targetId);
          sessionStorage.setItem("wiseflow_ops_selected_id", targetId);
          await loadInspector(targetId);
        } else {
          setSelectedDetails(null);
        }
      } catch (err) {
        setError(err.message || "Failed to connect to gateway backend.");
      } finally {
        setLoading(false);
      }
    },
    [selectedId, loadInspector]
  );

  useEffect(() => {
    refreshAll("");
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  async function handleSelectRow(id) {
    setSelectedId(id);
    sessionStorage.setItem("wiseflow_ops_selected_id", id);
    setActionFeedback("");
    await loadInspector(id);
  }

  async function handleSyncStripe() {
    if (!selectedDetails || actionBusy) {
      return;
    }
    setActionBusy(true);
    setActionFeedback("");
    try {
      const updated = await syncTransfer(selectedDetails.id);
      setSelectedDetails(updated);
      if (updated.status === "PAYMENT_PROCESSING") {
        setActionFeedback(
          "Stripe checkout is still waiting for card details (not submitted yet). Click 'Enter Card & Pay' to submit test card 4242 4242 4242 4242."
        );
      } else if (updated.status === "PAYOUT_COMPLETED") {
        setActionFeedback("Confirmed paid with Stripe! Multi-currency ledger posted.");
      } else {
        setActionFeedback(`Synced transfer status with Stripe: ${updated.status}`);
      }
      await refreshAll(updated.id);
    } catch (err) {
      setActionFeedback(err.message || "Sync failed.");
    } finally {
      setActionBusy(false);
    }
  }

  async function handleRefundSubmit(event) {
    event.preventDefault();
    if (!selectedDetails || actionBusy) {
      return;
    }
    const minor = majorToMinorUnits(refundMajorInput, selectedDetails.sourceCurrency);
    if (!minor) {
      setActionFeedback(
        `Enter a valid positive amount in ${selectedDetails.sourceCurrency.toUpperCase()}.`
      );
      return;
    }

    setActionBusy(true);
    setActionFeedback("");
    try {
      const updated = await refundTransfer(selectedDetails.id, {
        amountMinor: minor,
        reason: refundReason.trim() || "Requested by operator",
      });
      setSelectedDetails(updated);
      setActionFeedback(
        `Refunded ${formatMinorAmount(minor, selectedDetails.sourceCurrency)} via Stripe & incremented @Version to v${updated.version}.`
      );
      await refreshAll(updated.id);
    } catch (err) {
      setActionFeedback(err.message || "Refund failed.");
    } finally {
      setActionBusy(false);
    }
  }

  async function handleForgedWebhookTest() {
    setWebhookNotice("");
    const result = await testForgedWebhookSignature();
    setWebhookNotice(
      `HTTP ${result.status} ${result.code || "REJECTED"}: ${result.message || "Forged signature blocked"}`
    );
    await refreshAll(selectedId);
  }

  const volumeEntries = Object.entries(dashboard?.volumeSentByCurrency || {});
  const canRefund =
    selectedDetails &&
    selectedDetails.stripePaymentIntentId &&
    selectedDetails.remainingRefundableMinor > 0 &&
    ["FUNDS_COLLECTED", "PAYOUT_COMPLETED", "PARTIALLY_REFUNDED"].includes(selectedDetails.status);

  return (
    <div className="ops-shell">
      <div className="ops-header">
        <div>
          <h1>Operations & Double-Entry Ledger</h1>
          <p className="muted-copy">
            Inspect UPI and cross-border transfers, issue optimistic-locked Stripe refunds, and audit webhooks.
          </p>
        </div>
        <div className="btn-row">
          {health && (
            <span className={`status-pill tone-${health.stripeConfigured ? "success" : "danger"}`}>
              Stripe {health.stripeConfigured ? "Connected" : "Missing Key"}
            </span>
          )}
          <button
            type="button"
            className="btn-wise-secondary"
            disabled={loading}
            onClick={() => refreshAll(selectedId)}
          >
            {loading ? "Refreshing..." : "Refresh"}
          </button>
        </div>
      </div>

      {error && (
        <div className="alert alert-danger" role="alert">
          {error}
        </div>
      )}

      {dashboard && (
        <div className="kpi-grid">
          <div className="kpi-card">
            <span className="kpi-label">Total Transfers</span>
            <strong className="kpi-value num">{dashboard.totalTransfers}</strong>
          </div>
          <div className="kpi-card">
            <span className="kpi-label">Completed Payouts</span>
            <strong className="kpi-value num">{dashboard.completedCount}</strong>
          </div>
          <div className="kpi-card">
            <span className="kpi-label">Awaiting Authorization</span>
            <strong className="kpi-value num">{dashboard.awaitingCount}</strong>
          </div>
          <div className="kpi-card">
            <span className="kpi-label">Settled Volume by Currency</span>
            <div className="currency-chips num">
              {volumeEntries.length ? (
                volumeEntries.map(([cur, totalMinor]) => (
                  <span key={cur} className="currency-chip">
                    {formatMinorAmount(totalMinor, cur)}
                  </span>
                ))
              ) : (
                <span className="muted-copy">No settled transfers yet</span>
              )}
            </div>
          </div>
        </div>
      )}

      <div className="ops-grid">
        <section className="wise-card">
          <div className="card-header row-between">
            <h2>Recent Transfers</h2>
            <span className="muted-copy">{dashboard?.transfers?.length || 0} records</span>
          </div>

          <div className="table-wrap">
            <table className="ops-table">
              <thead>
                <tr>
                  <th>Transfer</th>
                  <th>Corridor & Rail</th>
                  <th>Send</th>
                  <th>Receive</th>
                  <th>Status</th>
                  <th>Created</th>
                </tr>
              </thead>
              <tbody>
                {(dashboard?.transfers || []).map((t) => {
                  const meta = statusMeta(t.status);
                  const active = t.id === selectedId;
                  return (
                    <tr
                      key={t.id}
                      className={active ? "selected-row" : ""}
                      onClick={() => handleSelectRow(t.id)}
                    >
                      <td className="mono">{t.id}</td>
                      <td>
                        <div>{corridorLabel(t.corridorType)}</div>
                        <span className="muted-inline mono">
                          {t.paymentMethod || "Pending"} · {t.recipientDeliveryRail}
                        </span>
                      </td>
                      <td className="num">{formatMinorAmount(t.sendAmountMinor, t.sourceCurrency)}</td>
                      <td className="num">
                        {formatMinorAmount(t.receiveAmountMinor, t.targetCurrency)}
                      </td>
                      <td>
                        <span className={`status-pill tone-${meta.tone}`}>{meta.label}</span>
                      </td>
                      <td>{formatTimestamp(t.createdAt)}</td>
                    </tr>
                  );
                })}
                {!dashboard?.transfers?.length && (
                  <tr>
                    <td colSpan={6} className="empty-cell">
                      No transfers created yet. Create a profile and send your first transfer.
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </section>

        <section className="wise-card">
          {!selectedDetails ? (
            <p className="muted-copy">Select a transfer row to inspect its rail, `@Version`, and ledger.</p>
          ) : (
            <div>
              <div className="card-header row-between">
                <div>
                  <span className="eyebrow mono">{selectedDetails.id}</span>
                  <h2>
                    {selectedDetails.senderName} → {selectedDetails.recipientName}
                  </h2>
                  <p className="muted-copy">
                    {corridorLabel(selectedDetails.corridorType)} ·{" "}
                    <span className="mono">
                      {selectedDetails.recipientDeliveryRail === "UPI"
                        ? selectedDetails.recipientUpiId
                        : `${selectedDetails.recipientBankName} ${selectedDetails.recipientBankRefMasked}`}
                    </span>
                  </p>
                </div>
                <span className="version-badge mono">@Version v{selectedDetails.version ?? 0}</span>
              </div>

              <div className="inspector-facts">
                <div>
                  <span className="fact-label">Payment Method</span>
                  <span className="mono">{selectedDetails.paymentMethod || "Pending"}</span>
                </div>
                <div>
                  <span className="fact-label">Stripe / UTR Ref</span>
                  <span className="mono">
                    {selectedDetails.upiTransactionRef ||
                      selectedDetails.stripePaymentIntentId ||
                      "Not initiated"}
                  </span>
                </div>
                <div>
                  <span className="fact-label">FX Rate</span>
                  <span className="num">
                    {formatRate(
                      selectedDetails.fxRate,
                      selectedDetails.sourceCurrency,
                      selectedDetails.targetCurrency
                    )}
                  </span>
                </div>
                <div>
                  <span className="fact-label">Refundable Balance</span>
                  <span className="num">
                    {formatMinorAmount(
                      selectedDetails.remainingRefundableMinor,
                      selectedDetails.sourceCurrency
                    )}
                  </span>
                </div>
              </div>

              <div className="btn-row">
                {(selectedDetails.status === "AWAITING_PAYMENT" ||
                  selectedDetails.status === "PAYMENT_PROCESSING") && (
                  <button
                    type="button"
                    className="btn-wise-primary"
                    onClick={() => onOpenTracker(selectedDetails.id, true)}
                  >
                    Enter Card & Pay →
                  </button>
                )}
                <button
                  type="button"
                  className="btn-wise-secondary"
                  disabled={actionBusy || !selectedDetails.stripePaymentIntentId}
                  onClick={handleSyncStripe}
                >
                  Sync with Stripe
                </button>
                <button
                  type="button"
                  className="btn-wise-secondary"
                  onClick={() => onOpenTracker(selectedDetails.id)}
                >
                  Open Live Tracker
                </button>
              </div>

              {actionFeedback && <div className="alert alert-info">{actionFeedback}</div>}

              {canRefund && (
                <form className="refund-box" onSubmit={handleRefundSubmit}>
                  <h3>Issue Refund ({selectedDetails.sourceCurrency.toUpperCase()})</h3>
                  <div className="refund-fields">
                    <input
                      type="text"
                      className="wise-input num"
                      placeholder={`Amount in ${selectedDetails.sourceCurrency.toUpperCase()}`}
                      value={refundMajorInput}
                      onChange={(e) => setRefundMajorInput(e.target.value)}
                    />
                    <input
                      type="text"
                      className="wise-input"
                      placeholder="Refund reason"
                      value={refundReason}
                      onChange={(e) => setRefundReason(e.target.value)}
                    />
                    <button type="submit" className="btn-wise-primary" disabled={actionBusy}>
                      {actionBusy ? "Processing..." : "Issue Refund"}
                    </button>
                  </div>
                </form>
              )}

              <div className="ledger-section">
                <h3>Double-Entry Multi-Currency Ledger</h3>
                <LedgerList entries={selectedDetails.ledger} />
              </div>
            </div>
          )}
        </section>
      </div>

      <section className="wise-card webhook-card">
        <div className="card-header row-between">
          <div>
            <h2>Stripe Webhook Verification Log</h2>
            <p className="muted-copy">
              Verifies <span className="mono">Stripe-Signature</span> headers and deduplicates event IDs.
            </p>
          </div>
          <button type="button" className="btn-wise-secondary" onClick={handleForgedWebhookTest}>
            Test Invalid Signature
          </button>
        </div>

        {webhookNotice && <div className="alert alert-info">{webhookNotice}</div>}

        <div className="table-wrap">
          <table className="ops-table">
            <thead>
              <tr>
                <th>Received</th>
                <th>Event ID</th>
                <th>Type</th>
                <th>Signature</th>
                <th>Outcome</th>
                <th>Message</th>
              </tr>
            </thead>
            <tbody>
              {(dashboard?.webhookLogs || []).map((log) => (
                <tr key={log.id}>
                  <td>{formatTimestamp(log.receivedAt)}</td>
                  <td className="mono">{log.stripeEventId || "—"}</td>
                  <td className="mono">{log.eventType}</td>
                  <td>
                    <span className={`status-pill tone-${log.signatureValid ? "success" : "danger"}`}>
                      {log.signatureValid ? "Valid" : "Rejected"}
                    </span>
                  </td>
                  <td className="mono">{log.outcome}</td>
                  <td>{log.message}</td>
                </tr>
              ))}
              {!dashboard?.webhookLogs?.length && (
                <tr>
                  <td colSpan={6} className="empty-cell">
                    No webhook callbacks recorded yet. Click “Test Invalid Signature” to verify signature rejection logging.
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}
