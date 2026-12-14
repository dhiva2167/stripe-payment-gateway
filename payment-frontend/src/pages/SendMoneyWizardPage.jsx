import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { loadStripe } from "@stripe/stripe-js";
import { Elements } from "@stripe/react-stripe-js";
import {
  cancelTransfer,
  createTransfer,
  getFxQuote,
  getPublicTransfer,
  lookupUserDirectory,
  payTransferWithUpi,
  refreshTransferQuote,
  startTransferPayment,
  STRIPE_PUBLISHABLE_KEY,
  verifyTransfer,
} from "../api/paymentApi";
import PaymentForm from "../components/PaymentForm";
import {
  CORRIDOR_COUNTRIES,
  corridorLabel,
  countryForCurrency,
  findCountryByCode,
  formatMinorAmount,
  formatRate,
  getCountdownState,
  minorToMajorInput,
  supportsUpiInCountry,
} from "../utils/currency";

const stripePromise = STRIPE_PUBLISHABLE_KEY ? loadStripe(STRIPE_PUBLISHABLE_KEY) : null;

const PURPOSES = [
  "Family Support",
  "Education & Tuition",
  "Invoice / Freelance Services",
  "Merchant Purchase",
  "Own Account Savings",
];

function createUuid() {
  if (typeof crypto !== "undefined" && typeof crypto.randomUUID === "function") {
    return crypto.randomUUID();
  }
  return `idem_${Date.now()}_${Math.random().toString(16).slice(2, 10)}`;
}

function draftStorageKey(userId) {
  return `wiseflow_tx_draft_${userId}`;
}

function readTxDraft(userId) {
  try {
    const raw = localStorage.getItem(draftStorageKey(userId));
    return raw ? JSON.parse(raw) : {};
  } catch {
    return {};
  }
}

/**
 * Steps 2 to 5 of the Gateway Flow (only reachable AFTER Step 1 User Profile is created):
 * Step A (Screen 2): Choose Corridor (India -> India, India -> International, International -> India)
 * Step B (Screen 3): Enter Receiver Details (enforces India/Singapore UPI vs mandatory Bank Account)
 * Step C (Screen 4): Enter Amount & Inspect Live FX / Zero-Fee Domestic Quote
 * Step D (Screen 5): Authorize with 4-digit UPI PIN OR Stripe Card Checkout
 */
export default function SendMoneyWizardPage({
  activeUser,
  onOpenProfile,
  onOpenTracker,
  onSwitchToCorridorUser,
}) {
  const [savedDraft] = useState(() => readTxDraft(activeUser.id));

  // 1 = Choose Corridor, 2 = Receiver Details, 3 = Amount & FX, 4 = Authorize & Pay
  const [step, setStep] = useState(savedDraft.step || 1);

  // Corridor & Currency state
  const isSenderInIndia = activeUser?.countryCode === "IN";
  const [corridorType, setCorridorType] = useState(
    savedDraft.corridorType || (isSenderInIndia ? "INDIA_DOMESTIC_UPI" : "INTERNATIONAL_TO_INDIA")
  );
  const [sourceCurrency, setSourceCurrency] = useState(
    savedDraft.sourceCurrency || activeUser?.homeCurrency || "inr"
  );
  const [targetCurrency, setTargetCurrency] = useState(savedDraft.targetCurrency || "inr");

  // Receiver details (Step 2)
  const [recipientCountryCode, setRecipientCountryCode] = useState(
    savedDraft.recipientCountryCode || "IN"
  );
  const [deliveryRail, setDeliveryRail] = useState(savedDraft.deliveryRail || "UPI");
  const [lookupQuery, setLookupQuery] = useState(savedDraft.lookupQuery || "");
  const [lookupStatus, setLookupStatus] = useState("");
  const [recipientName, setRecipientName] = useState(savedDraft.recipientName || "");
  const [recipientUpiId, setRecipientUpiId] = useState(savedDraft.recipientUpiId || "");
  const [recipientBankName, setRecipientBankName] = useState(savedDraft.recipientBankName || "");
  const [recipientBankRef, setRecipientBankRef] = useState(savedDraft.recipientBankRef || "");
  const [recipientRoutingCode, setRecipientRoutingCode] = useState(
    savedDraft.recipientRoutingCode || ""
  );
  const [purpose, setPurpose] = useState(savedDraft.purpose || PURPOSES[0]);

  // Amount & FX quote (Step 3)
  const [activeSide, setActiveSide] = useState(savedDraft.activeSide || "send");
  const [sendInput, setSendInput] = useState(
    savedDraft.sendInput || (isSenderInIndia ? "500.00" : "100.00")
  );
  const [receiveInput, setReceiveInput] = useState(
    savedDraft.receiveInput || (isSenderInIndia ? "500.00" : "8395.08")
  );
  const [quote, setQuote] = useState(null);
  const [quoteLoading, setQuoteLoading] = useState(false);
  const [quoteError, setQuoteError] = useState("");

  // Authorization & Payment (Step 4)
  const [draftKey, setDraftKey] = useState(() => savedDraft.draftKey || createUuid());
  const [lockedTransfer, setLockedTransfer] = useState(null);
  const [fundingMethod, setFundingMethod] = useState(
    savedDraft.fundingMethod || (activeUser?.hasUpiEnabled ? "UPI" : "STRIPE_CARD")
  );
  const [upiPin, setUpiPin] = useState("");
  const [clientSecret, setClientSecret] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState("");
  const [nowMs, setNowMs] = useState(() => Date.now());

  const quoteSeq = useRef(0);

  const clearSavedDraft = useCallback(() => {
    try {
      localStorage.removeItem(draftStorageKey(activeUser.id));
    } catch {
      // Ignore storage error
    }
  }, [activeUser.id]);

  // Persist in-progress wizard details cleanly so browser refresh never wipes entered data
  useEffect(() => {
    try {
      localStorage.setItem(
        draftStorageKey(activeUser.id),
        JSON.stringify({
          step,
          corridorType,
          sourceCurrency,
          targetCurrency,
          recipientCountryCode,
          deliveryRail,
          lookupQuery,
          recipientName,
          recipientUpiId,
          recipientBankName,
          recipientBankRef,
          recipientRoutingCode,
          purpose,
          activeSide,
          sendInput,
          receiveInput,
          fundingMethod,
          draftKey,
          lockedTransferId: lockedTransfer?.id || null,
        })
      );
    } catch {
      // Ignore storage quota issues
    }
  }, [
    activeUser.id,
    step,
    corridorType,
    sourceCurrency,
    targetCurrency,
    recipientCountryCode,
    deliveryRail,
    lookupQuery,
    recipientName,
    recipientUpiId,
    recipientBankName,
    recipientBankRef,
    recipientRoutingCode,
    purpose,
    activeSide,
    sendInput,
    receiveInput,
    fundingMethod,
    draftKey,
    lockedTransfer?.id,
  ]);

  // If user refreshed while a transfer was already locked in MongoDB, restore its live state & Stripe secret
  useEffect(() => {
    const existingId = savedDraft.lockedTransferId;
    if (!existingId) {
      return undefined;
    }
    let cancelled = false;
    getPublicTransfer(existingId)
      .then(async (order) => {
        if (cancelled) {
          return;
        }
        if (order.status === "PAYOUT_COMPLETED" || order.status === "CANCELLED") {
          clearSavedDraft();
          setStep(1);
          return;
        }
        setLockedTransfer(order);
        if (order.status === "PAYMENT_PROCESSING" && order.paymentMethod === "STRIPE_CARD") {
          const pay = await startTransferPayment(order.id);
          if (!cancelled) {
            setClientSecret(pay.clientSecret);
          }
        }
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, [savedDraft.lockedTransferId, clearSavedDraft]);

  useEffect(() => {
    if (!lockedTransfer?.quoteExpiresAt) {
      return undefined;
    }
    const timer = setInterval(() => setNowMs(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [lockedTransfer?.quoteExpiresAt]);

  // Live quote fetch whenever Step 3 (Amount) or currencies change
  useEffect(() => {
    if (step < 3) {
      return undefined;
    }
    const rawValue = activeSide === "send" ? sendInput : receiveInput;
    const numeric = Number(String(rawValue).replace(/,/g, "").trim());
    if (!Number.isFinite(numeric) || numeric <= 0) {
      return undefined;
    }

    const seq = ++quoteSeq.current;
    const timer = setTimeout(async () => {
      setQuoteLoading(true);
      setQuoteError("");
      try {
        const res = await getFxQuote({
          source: sourceCurrency,
          target: targetCurrency,
          sendAmount: activeSide === "send" ? numeric : undefined,
          receiveAmount: activeSide === "receive" ? numeric : undefined,
        });
        if (quoteSeq.current !== seq) {
          return;
        }
        setQuote(res);
        if (activeSide === "send") {
          setReceiveInput(minorToMajorInput(res.receiveAmountMinor, res.targetCurrency));
        } else {
          setSendInput(minorToMajorInput(res.sendAmountMinor, res.sourceCurrency));
        }
      } catch (err) {
        if (quoteSeq.current === seq) {
          setQuoteError(err.message || "Unable to fetch quote.");
        }
      } finally {
        if (quoteSeq.current === seq) {
          setQuoteLoading(false);
        }
      }
    }, 200);

    return () => clearTimeout(timer);
  }, [step, sourceCurrency, targetCurrency, activeSide, sendInput, receiveInput]);

  const countdown = useMemo(
    () => getCountdownState(lockedTransfer?.quoteExpiresAt, nowMs),
    [lockedTransfer?.quoteExpiresAt, nowMs]
  );

  function selectCorridor(nextCorridor) {
    setSubmitError("");
    setLockedTransfer(null);
    setClientSecret("");
    setDraftKey(createUuid());

    if (nextCorridor === "INDIA_DOMESTIC_UPI") {
      setCorridorType("INDIA_DOMESTIC_UPI");
      setSourceCurrency("inr");
      setTargetCurrency("inr");
      setRecipientCountryCode("IN");
      setDeliveryRail("UPI");
      setFundingMethod("UPI");
      setSendInput("500.00");
      setStep(2);
      return;
    }

    if (nextCorridor === "INDIA_TO_INTERNATIONAL") {
      setCorridorType("INDIA_TO_INTERNATIONAL");
      setSourceCurrency("inr");
      setTargetCurrency("usd");
      setRecipientCountryCode("US");
      setDeliveryRail("BANK_ACCOUNT"); // Mandatory for US (since UPI works only in IN & SG)
      setFundingMethod(activeUser?.hasUpiEnabled ? "UPI" : "STRIPE_CARD");
      setSendInput("10000.00");
      setStep(2);
      return;
    }

    // INTERNATIONAL_TO_INDIA
    setCorridorType("INTERNATIONAL_TO_INDIA");
    setSourceCurrency(activeUser?.countryCode !== "IN" ? activeUser.homeCurrency : "usd");
    setTargetCurrency("inr");
    setRecipientCountryCode("IN");
    setDeliveryRail("UPI");
    setFundingMethod(activeUser?.hasUpiEnabled ? "UPI" : "STRIPE_CARD");
    setSendInput("100.00");
    setStep(2);
  }

  function handleInternationalCountryChange(nextCode) {
    const info = findCountryByCode(nextCode);
    setRecipientCountryCode(info.countryCode);
    setTargetCurrency(info.currency);
    // Strict constraint: UPI works ONLY in India and Singapore
    if (!supportsUpiInCountry(info.countryCode)) {
      setDeliveryRail("BANK_ACCOUNT");
      setRecipientUpiId("");
    }
  }

  async function handleLookupRecipient() {
    if (!lookupQuery.trim()) {
      return;
    }
    setLookupStatus("Searching directory...");
    try {
      const found = await lookupUserDirectory(lookupQuery.trim());
      setRecipientName(found.fullName);
      setRecipientCountryCode(found.countryCode);
      setTargetCurrency(found.homeCurrency);
      if (found.hasUpiEnabled && found.upiId && supportsUpiInCountry(found.countryCode)) {
        setDeliveryRail("UPI");
        setRecipientUpiId(found.upiId);
      } else {
        setDeliveryRail("BANK_ACCOUNT");
        setRecipientBankName(found.bankName);
        setRecipientRoutingCode(found.bankRoutingCode);
      }
      setLookupStatus(`Found verified user: ${found.fullName} (${found.residencyCountry})`);
    } catch (err) {
      setLookupStatus(err.message || "User not found in directory.");
    }
  }

  function validateStep2Receiver() {
    if (recipientName.trim().length < 2) {
      return false;
    }
    if (deliveryRail === "UPI") {
      return (
        supportsUpiInCountry(recipientCountryCode) &&
        recipientUpiId.includes("@") &&
        !recipientUpiId.includes(" ")
      );
    }
    return (
      recipientBankName.trim().length >= 2 &&
      recipientBankRef.trim().length >= 4 &&
      recipientRoutingCode.trim().length >= 4
    );
  }

  async function ensureLockedTransferCreated() {
    if (lockedTransfer) {
      return lockedTransfer;
    }
    const numericSend = Number(String(sendInput).replace(/,/g, "").trim());
    const numericReceive = Number(String(receiveInput).replace(/,/g, "").trim());
    const recipientInfo = findCountryByCode(recipientCountryCode);

    const payload = {
      senderUserId: activeUser.id,
      senderName: activeUser.fullName,
      senderCountry: activeUser.residencyCountry,
      corridorType,
      recipientName: recipientName.trim(),
      recipientCountry: recipientInfo.countryName,
      recipientDeliveryRail: deliveryRail,
      recipientBankName: deliveryRail === "BANK_ACCOUNT" ? recipientBankName.trim() : null,
      recipientBankRef: deliveryRail === "BANK_ACCOUNT" ? recipientBankRef.trim() : null,
      recipientRoutingCode: deliveryRail === "BANK_ACCOUNT" ? recipientRoutingCode.trim() : null,
      recipientUpiId: deliveryRail === "UPI" ? recipientUpiId.trim() : null,
      purpose,
      sourceCurrency,
      targetCurrency,
      sendAmount: activeSide === "send" ? numericSend : null,
      receiveAmount: activeSide === "receive" ? numericReceive : null,
    };

    const created = await createTransfer(payload, draftKey);
    setLockedTransfer(created);
    return created;
  }

  async function handlePayWithUpiPin(event) {
    event.preventDefault();
    if (submitting) {
      return;
    }
    setSubmitting(true);
    setSubmitError("");
    try {
      const transfer = await ensureLockedTransferCreated();
      const paid = await payTransferWithUpi(transfer.id, upiPin.trim());
      setUpiPin("");
      clearSavedDraft();
      onOpenTracker(paid.id);
    } catch (err) {
      setSubmitError(err.message || "UPI authorization failed.");
    } finally {
      setSubmitting(false);
    }
  }

  async function handleOpenStripeCheckout() {
    if (submitting) {
      return;
    }
    setSubmitting(true);
    setSubmitError("");
    try {
      const transfer = await ensureLockedTransferCreated();
      const paymentInfo = await startTransferPayment(transfer.id);
      setClientSecret(paymentInfo.clientSecret);
    } catch (err) {
      setSubmitError(err.message || "Unable to open Stripe card checkout.");
    } finally {
      setSubmitting(false);
    }
  }

  async function handleRefreshExpiredQuote() {
    if (!lockedTransfer || submitting) {
      return;
    }
    setSubmitting(true);
    setSubmitError("");
    try {
      const refreshed = await refreshTransferQuote(lockedTransfer.id);
      setLockedTransfer(refreshed);
      setClientSecret("");
    } catch (err) {
      setSubmitError(err.message || "Failed to refresh FX quote.");
    } finally {
      setSubmitting(false);
    }
  }

  async function handleCancelDraft() {
    if (!lockedTransfer || submitting) {
      return;
    }
    setSubmitting(true);
    try {
      await cancelTransfer(lockedTransfer.id);
      setLockedTransfer(null);
      setClientSecret("");
      setDraftKey(createUuid());
      clearSavedDraft();
      setStep(1);
    } catch (err) {
      setSubmitError(err.message || "Unable to cancel draft.");
    } finally {
      setSubmitting(false);
    }
  }

  async function handleStripePaymentFinished() {
    if (!lockedTransfer) {
      return;
    }
    try {
      await verifyTransfer(lockedTransfer.id);
    } catch {
      // Tracker will also verify if webhook settles slightly after redirect
    }
    clearSavedDraft();
    onOpenTracker(lockedTransfer.id);
  }

  const recipientCountryInfo = findCountryByCode(recipientCountryCode);
  const destinationSupportsUpi = supportsUpiInCountry(recipientCountryCode);
  const isDomestic = corridorType === "INDIA_DOMESTIC_UPI";
  const canUseUpiAsSender = Boolean(activeUser?.hasUpiEnabled);

  const receiverBankHint =
    recipientCountryCode === "IN"
      ? "IFSC Code (e.g. SBIN0004321)"
      : "SWIFT / BIC / Routing Code (e.g. CHASUS33)";

  return (
    <div className="wizard-shell wide">
      {/* Persistent Signed-In Profile Bar (Account exists first!) */}
      <div className="account-strip">
        <div className="account-strip-left">
          <div className="avatar-badge">{activeUser.fullName.slice(0, 1).toUpperCase()}</div>
          <div>
            <div className="account-strip-name">
              {activeUser.fullName} · {activeUser.residencyCountry} ({activeUser.homeCurrency.toUpperCase()})
            </div>
            <div className="account-strip-meta">
              <span>
                {activeUser.bankName} <span className="mono">{activeUser.accountNumberMasked}</span>
              </span>
              {activeUser.hasUpiEnabled && (
                <span className="upi-pill mono">UPI: {activeUser.upiId}</span>
              )}
            </div>
          </div>
        </div>
        <div className="btn-row">
          {step > 1 && !lockedTransfer && (
            <button
              type="button"
              className="link-btn"
              onClick={() => {
                clearSavedDraft();
                setLookupQuery("");
                setLookupStatus("");
                setRecipientName("");
                setRecipientUpiId("");
                setRecipientBankName("");
                setRecipientBankRef("");
                setRecipientRoutingCode("");
                setDraftKey(createUuid());
                setStep(1);
              }}
            >
              Reset draft
            </button>
          )}
          <button type="button" className="btn-wise-secondary" onClick={onOpenProfile}>
            Profile & Switch User
          </button>
        </div>
      </div>

      {/* Screen Progress Stepper */}
      <div className="wizard-stepper" aria-label="Payment flow steps">
        {[
          { num: 1, label: "Corridor" },
          { num: 2, label: "Receiver" },
          { num: 3, label: "Amount & FX" },
          { num: 4, label: "Authorize & Pay" },
        ].map((item) => {
          const state = step === item.num ? "current" : step > item.num ? "done" : "upcoming";
          return (
            <button
              key={item.num}
              type="button"
              className={`step-pill ${state}`}
              disabled={item.num > step || Boolean(lockedTransfer)}
              onClick={() => item.num < step && !lockedTransfer && setStep(item.num)}
            >
              <span className="step-num">{step > item.num ? "✓" : item.num}</span>
              <span>{item.label}</span>
            </button>
          );
        })}
      </div>

      {/* SCREEN 2: Choose Payment Corridor */}
      {step === 1 && (
        <section className="wise-card">
          <div className="card-header">
            <h1>Where are you sending money today?</h1>
            <p className="muted-copy">
              Your residency is <strong>{activeUser.residencyCountry}</strong>. Select a corridor below
              {isSenderInIndia ? " or switch to an international account for inward remittance." : "."}
            </p>
          </div>

          <div className="corridor-cards">
            <div className={`corridor-card ${!isSenderInIndia ? "dimmed" : ""}`}>
              <div className="corridor-card-top">
                <span className="status-pill tone-success">UPI Instant · ₹0 Fee</span>
                <h3>India → India</h3>
                <p className="muted-copy">
                  PhonePe/GPay style INR payment using UPI handle, phone lookup, and your 4-digit UPI PIN.
                </p>
              </div>
              {isSenderInIndia ? (
                <button
                  type="button"
                  className="btn-wise-primary btn-block"
                  onClick={() => selectCorridor("INDIA_DOMESTIC_UPI")}
                >
                  Send within India →
                </button>
              ) : (
                <button
                  type="button"
                  className="btn-wise-secondary btn-block"
                  onClick={() => onSwitchToCorridorUser("IN")}
                >
                  Switch to Indian Profile to Send
                </button>
              )}
            </div>

            <div className={`corridor-card ${!isSenderInIndia ? "dimmed" : ""}`}>
              <div className="corridor-card-top">
                <span className="status-pill tone-info">Cross-Border FX</span>
                <h3>India → International</h3>
                <p className="muted-copy">
                  Send from India via UPI PIN or Card. Abroad requires full receiver bank details (UPI works only in India & Singapore).
                </p>
              </div>
              {isSenderInIndia ? (
                <button
                  type="button"
                  className="btn-wise-primary btn-block"
                  onClick={() => selectCorridor("INDIA_TO_INTERNATIONAL")}
                >
                  Send Abroad →
                </button>
              ) : (
                <button
                  type="button"
                  className="btn-wise-secondary btn-block"
                  onClick={() => onSwitchToCorridorUser("IN")}
                >
                  Switch to Indian Profile to Send
                </button>
              )}
            </div>

            <div className={`corridor-card ${isSenderInIndia ? "dimmed" : ""}`}>
              <div className="corridor-card-top">
                <span className="status-pill tone-warn">Inward to UPI / Bank</span>
                <h3>International → India</h3>
                <p className="muted-copy">
                  Fund from abroad via Stripe Card (or SG UPI) and deliver INR straight to an Indian UPI ID or bank + IFSC.
                </p>
              </div>
              {!isSenderInIndia ? (
                <button
                  type="button"
                  className="btn-wise-primary btn-block"
                  onClick={() => selectCorridor("INTERNATIONAL_TO_INDIA")}
                >
                  Send to India →
                </button>
              ) : (
                <button
                  type="button"
                  className="btn-wise-secondary btn-block"
                  onClick={() => onSwitchToCorridorUser("US")}
                >
                  Switch to International Profile
                </button>
              )}
            </div>
          </div>
        </section>
      )}

      {/* SCREEN 3: Receiver Details (Enforces Bank Details Abroad vs UPI in IN/SG) */}
      {step === 2 && (
        <section className="wise-card">
          <div className="card-header row-between">
            <div>
              <span className="eyebrow">{corridorLabel(corridorType)}</span>
              <h1>Who is receiving this transfer?</h1>
              <p className="muted-copy">
                Verify the destination account or UPI handle before entering any amount.
              </p>
            </div>
            <button type="button" className="link-btn" onClick={() => setStep(1)}>
              Change corridor
            </button>
          </div>

          {/* Quick Directory Lookup for Registered Users */}
          {(corridorType === "INDIA_DOMESTIC_UPI" ||
            corridorType === "INTERNATIONAL_TO_INDIA" ||
            destinationSupportsUpi) && (
            <div className="lookup-inline">
              <div className="lookup-bar" style={{ marginBottom: 6 }}>
                <input
                  type="text"
                  className="wise-input mono"
                  placeholder="Find registered user by UPI ID (e.g. priya@upipay) or phone"
                  value={lookupQuery}
                  onChange={(e) => setLookupQuery(e.target.value)}
                />
                <button type="button" className="btn-wise-secondary" onClick={handleLookupRecipient}>
                  Look up
                </button>
              </div>
              {lookupStatus && <div className="field-hint">{lookupStatus}</div>}
            </div>
          )}

          <div className="form-grid" style={{ marginTop: 14 }}>
            {corridorType === "INDIA_TO_INTERNATIONAL" && (
              <div className="field-group">
                <label htmlFor="recv-country">Destination Country</label>
                <select
                  id="recv-country"
                  className="wise-input"
                  value={recipientCountryCode}
                  onChange={(e) => handleInternationalCountryChange(e.target.value)}
                >
                  {CORRIDOR_COUNTRIES.filter((c) => c.countryCode !== "IN").map((c) => (
                    <option key={c.countryCode} value={c.countryCode}>
                      {c.countryName} ({c.currency.toUpperCase()})
                      {c.supportsUpi ? " · UPI/PayNow Available" : " · Bank Account Required"}
                    </option>
                  ))}
                </select>
              </div>
            )}

            {/* Delivery Rail Picker: UPI allowed ONLY when destination is India or Singapore */}
            <div className="field-group">
              <label>How should the receiver get the money?</label>
              <div className="rail-toggle">
                <button
                  type="button"
                  className={`rail-btn ${deliveryRail === "UPI" ? "active" : ""}`}
                  disabled={!destinationSupportsUpi}
                  onClick={() => setDeliveryRail("UPI")}
                >
                  UPI Handle {destinationSupportsUpi ? "(Instant)" : "(India & Singapore only)"}
                </button>
                <button
                  type="button"
                  className={`rail-btn ${deliveryRail === "BANK_ACCOUNT" ? "active" : ""}`}
                  onClick={() => setDeliveryRail("BANK_ACCOUNT")}
                >
                  Bank Account + {recipientCountryCode === "IN" ? "IFSC" : "SWIFT"}
                </button>
              </div>
              {!destinationSupportsUpi && (
                <div className="honest-note" style={{ marginTop: 8, marginBottom: 0 }}>
                  <strong>Rule enforced:</strong> UPI works only in <strong>India and Singapore</strong>.{" "}
                  Sending to {recipientCountryInfo.countryName} requires the receiver&apos;s full bank account details.
                </div>
              )}
            </div>

            <div className="field-group">
              <label htmlFor="recv-name">Receiver Full Name</label>
              <input
                id="recv-name"
                type="text"
                className="wise-input"
                placeholder="e.g. Priya Nair or Liam Carter"
                value={recipientName}
                onChange={(e) => setRecipientName(e.target.value)}
              />
            </div>

            {deliveryRail === "UPI" ? (
              <div className="field-group">
                <label htmlFor="recv-upi">Receiver UPI ID</label>
                <input
                  id="recv-upi"
                  type="text"
                  className="wise-input mono"
                  placeholder={recipientCountryCode === "SG" ? "e.g. mei@upisg" : "e.g. priya@upipay"}
                  value={recipientUpiId}
                  onChange={(e) => setRecipientUpiId(e.target.value)}
                />
              </div>
            ) : (
              <>
                <div className="field-group">
                  <label htmlFor="recv-bank-name">Receiver Bank Name</label>
                  <input
                    id="recv-bank-name"
                    type="text"
                    className="wise-input"
                    placeholder={recipientCountryCode === "IN" ? "e.g. State Bank of India" : "e.g. JPMorgan Chase"}
                    value={recipientBankName}
                    onChange={(e) => setRecipientBankName(e.target.value)}
                  />
                </div>
                <div className="two-col">
                  <div className="field-group">
                    <label htmlFor="recv-bank-ref">Account Number / IBAN</label>
                    <input
                      id="recv-bank-ref"
                      type="text"
                      className="wise-input mono"
                      placeholder="Stored masked as ****1234"
                      value={recipientBankRef}
                      onChange={(e) => setRecipientBankRef(e.target.value)}
                    />
                  </div>
                  <div className="field-group">
                    <label htmlFor="recv-routing">{receiverBankHint}</label>
                    <input
                      id="recv-routing"
                      type="text"
                      className="wise-input mono"
                      placeholder={recipientCountryCode === "IN" ? "SBIN0004321" : "CHASUS33"}
                      value={recipientRoutingCode}
                      onChange={(e) => setRecipientRoutingCode(e.target.value)}
                    />
                  </div>
                </div>
              </>
            )}

            <div className="field-group">
              <label htmlFor="recv-purpose">Transfer Purpose</label>
              <select
                id="recv-purpose"
                className="wise-input"
                value={purpose}
                onChange={(e) => setPurpose(e.target.value)}
              >
                {PURPOSES.map((p) => (
                  <option key={p} value={p}>
                    {p}
                  </option>
                ))}
              </select>
            </div>
          </div>

          <div className="wizard-actions">
            <button type="button" className="btn-wise-secondary" onClick={() => setStep(1)}>
              Back
            </button>
            <button
              type="button"
              className="btn-wise-primary"
              disabled={!validateStep2Receiver()}
              onClick={() => setStep(3)}
            >
              Continue to Amount →
            </button>
          </div>
        </section>
      )}

      {/* SCREEN 4: Amount & Live FX / Zero-Fee Domestic Calculation */}
      {step === 3 && (
        <section className="wise-card">
          <div className="card-header">
            <span className="eyebrow">
              {corridorLabel(corridorType)} · To {recipientName}
            </span>
            <h1>How much do you want to send?</h1>
            <p className="muted-copy">
              {isDomestic
                ? "Domestic India UPI payments carry ₹0 gateway fee."
                : "Cross-border transfers include a 0.65% fee and a 15-minute locked mid-market rate."}
            </p>
          </div>

          <div className="calculator-stack">
            <div className="money-box">
              <label className="money-label" htmlFor="send-amt">
                You send ({sourceCurrency.toUpperCase()})
              </label>
              <div className="money-row">
                <input
                  id="send-amt"
                  type="number"
                  min="1"
                  step={sourceCurrency === "jpy" ? "1" : "0.01"}
                  className="money-input num"
                  value={sendInput}
                  onChange={(e) => {
                    setActiveSide("send");
                    setSendInput(e.target.value);
                  }}
                />
                {corridorType === "INTERNATIONAL_TO_INDIA" && (
                  <select
                    aria-label="Source currency"
                    className="currency-select"
                    value={sourceCurrency}
                    onChange={(e) => setSourceCurrency(e.target.value)}
                  >
                    {CORRIDOR_COUNTRIES.filter((c) => c.countryCode !== "IN").map((c) => (
                      <option key={c.currency} value={c.currency}>
                        {c.currency.toUpperCase()}
                      </option>
                    ))}
                  </select>
                )}
                {corridorType !== "INTERNATIONAL_TO_INDIA" && (
                  <span className="currency-badge-fixed">INR</span>
                )}
              </div>
            </div>

            <div className="breakdown-timeline">
              <div className="breakdown-item">
                <span className="breakdown-dot">−</span>
                <span className="breakdown-value num">
                  {quote ? formatMinorAmount(quote.feeMinor, quote.sourceCurrency) : "—"}
                </span>
                <span className="breakdown-desc">
                  {isDomestic ? "Domestic UPI fee (Free)" : "Gateway & FX fee (0.65%)"}
                </span>
              </div>
              {!isDomestic && (
                <div className="breakdown-item">
                  <span className="breakdown-dot">×</span>
                  <span className="breakdown-value rate-badge num">
                    {quote ? formatRate(quote.fxRate, quote.sourceCurrency, quote.targetCurrency) : "Calculating..."}
                  </span>
                  <span className="breakdown-desc">15-min locked mid-market rate</span>
                </div>
              )}
            </div>

            <div className="money-box">
              <label className="money-label" htmlFor="recv-amt">
                {recipientName} receives ({targetCurrency.toUpperCase()})
              </label>
              <div className="money-row">
                <input
                  id="recv-amt"
                  type="number"
                  min="1"
                  step={targetCurrency === "jpy" ? "1" : "0.01"}
                  className="money-input num"
                  value={receiveInput}
                  onChange={(e) => {
                    setActiveSide("receive");
                    setReceiveInput(e.target.value);
                  }}
                />
                <span className="currency-badge-fixed">{targetCurrency.toUpperCase()}</span>
              </div>
            </div>
          </div>

          {quoteError && <div className="alert alert-danger">{quoteError}</div>}

          <div className="wizard-actions">
            <button type="button" className="btn-wise-secondary" onClick={() => setStep(2)}>
              Back
            </button>
            <button
              type="button"
              className="btn-wise-primary"
              disabled={!quote || quoteLoading || Boolean(quoteError)}
              onClick={() => setStep(4)}
            >
              {quoteLoading ? "Updating..." : "Review & Authorize →"}
            </button>
          </div>
        </section>
      )}

      {/* SCREEN 5: Review & Authorize (4-digit UPI PIN OR Stripe Card Checkout) */}
      {step === 4 && (
        <section className="wise-card">
          <div className="card-header row-between">
            <div>
              <span className="eyebrow">{corridorLabel(corridorType)}</span>
              <h1>Confirm & authorize payment</h1>
              <p className="muted-copy">
                {countryForCurrency(sourceCurrency)} ({sourceCurrency.toUpperCase()}) → {recipientCountryInfo.countryName} (
                {targetCurrency.toUpperCase()})
              </p>
            </div>
            {lockedTransfer && (
              <div className={`lock-badge ${countdown.expired ? "expired" : ""} num`}>
                {countdown.expired ? "Quote expired" : `Rate locked ${countdown.label}`}
              </div>
            )}
          </div>

          <div className="summary-sheet">
            <div className="summary-row">
              <span>You send</span>
              <strong className="num">
                {formatMinorAmount(
                  lockedTransfer ? lockedTransfer.sendAmountMinor : quote?.sendAmountMinor,
                  sourceCurrency
                )}
              </strong>
            </div>
            <div className="summary-row muted">
              <span>Gateway fee</span>
              <span className="num">
                {formatMinorAmount(lockedTransfer ? lockedTransfer.feeMinor : quote?.feeMinor, sourceCurrency)}
              </span>
            </div>
            {!isDomestic && (
              <div className="summary-row muted">
                <span>Locked FX rate</span>
                <span className="num">
                  {formatRate(lockedTransfer ? lockedTransfer.fxRate : quote?.fxRate, sourceCurrency, targetCurrency)}
                </span>
              </div>
            )}
            <div className="summary-divider" />
            <div className="summary-row highlight">
              <span>{recipientName} gets</span>
              <strong className="num">
                {formatMinorAmount(
                  lockedTransfer ? lockedTransfer.receiveAmountMinor : quote?.receiveAmountMinor,
                  targetCurrency
                )}
              </strong>
            </div>
            <div className="summary-meta">
              <span>
                Delivery rail: <strong>{deliveryRail === "UPI" ? `UPI (${recipientUpiId})` : `${recipientBankName} ****${recipientBankRef.slice(-4)} (${recipientRoutingCode.toUpperCase()})`}</strong>
              </span>
              <span>Purpose: {purpose}</span>
            </div>
          </div>

          {/* Payment Rail Switcher (when sender has UPI AND corridor supports choosing) */}
          {!lockedTransfer && (
            <div className="field-group" style={{ marginTop: 18 }}>
              <label>Pay using</label>
              <div className="rail-toggle">
                {canUseUpiAsSender && (
                  <button
                    type="button"
                    className={`rail-btn ${fundingMethod === "UPI" ? "active" : ""}`}
                    onClick={() => setFundingMethod("UPI")}
                  >
                    UPI PIN ({activeUser.upiId})
                  </button>
                )}
                {!isDomestic && (
                  <button
                    type="button"
                    className={`rail-btn ${fundingMethod === "STRIPE_CARD" ? "active" : ""}`}
                    onClick={() => setFundingMethod("STRIPE_CARD")}
                  >
                    International Card (Stripe)
                  </button>
                )}
              </div>
            </div>
          )}

          {submitError && <div className="alert alert-danger">{submitError}</div>}

          {lockedTransfer && countdown.expired ? (
            <div className="wizard-actions">
              <button type="button" className="btn-wise-secondary" onClick={handleCancelDraft}>
                Cancel transfer
              </button>
              <button
                type="button"
                className="btn-wise-primary"
                disabled={submitting}
                onClick={handleRefreshExpiredQuote}
              >
                {submitting ? "Refreshing..." : "Refresh 15-min FX rate"}
              </button>
            </div>
          ) : fundingMethod === "UPI" && canUseUpiAsSender && !clientSecret ? (
            <form className="upi-pin-card" onSubmit={handlePayWithUpiPin}>
              <div className="field-group">
                <div className="row-between">
                  <label htmlFor="upi-pin-auth">Enter 4-Digit UPI PIN for {activeUser.upiId}</label>
                  {activeUser.email?.includes("@demo.") && (
                    <button
                      type="button"
                      className="link-btn"
                      onClick={() => setUpiPin("1234")}
                    >
                      Fill Demo PIN (1234)
                    </button>
                  )}
                </div>
                <input
                  id="upi-pin-auth"
                  type="password"
                  maxLength={4}
                  required
                  className="wise-input mono"
                  placeholder="Enter 4 digits (Demo accounts: 1234)"
                  value={upiPin}
                  onChange={(e) => setUpiPin(e.target.value)}
                />
                {activeUser.email?.includes("@demo.") && (
                  <span className="field-hint">
                    Demo account PIN is <strong className="mono">1234</strong>.
                  </span>
                )}
              </div>
              <div className="wizard-actions">
                <button
                  type="button"
                  className="btn-wise-secondary"
                  disabled={submitting || Boolean(lockedTransfer)}
                  onClick={() => setStep(3)}
                >
                  Back
                </button>
                <button type="submit" className="btn-wise-primary" disabled={submitting}>
                  {submitting
                    ? "Authorizing UPI transfer..."
                    : `Authorize & Pay ${formatMinorAmount(quote?.sendAmountMinor, sourceCurrency)}`}
                </button>
              </div>
            </form>
          ) : !clientSecret ? (
            <div className="wizard-actions">
              <button
                type="button"
                className="btn-wise-secondary"
                disabled={submitting || Boolean(lockedTransfer)}
                onClick={() => setStep(3)}
              >
                Back
              </button>
              <button
                type="button"
                className="btn-wise-primary"
                disabled={submitting}
                onClick={handleOpenStripeCheckout}
              >
                {submitting ? "Opening Stripe checkout..." : "Lock Rate & Open Stripe Card Form"}
              </button>
            </div>
          ) : (
            <div className="stripe-panel">
              <div className="stripe-panel-head">
                <div>
                  <h3>Complete payment via Stripe</h3>
                  <p className="muted-copy mono">{lockedTransfer.id}</p>
                </div>
                <button
                  type="button"
                  className="link-btn"
                  onClick={() => onOpenTracker(lockedTransfer.id)}
                >
                  Open tracker →
                </button>
              </div>

              <div className="honest-note" style={{ marginBottom: 14 }}>
                <strong>Stripe Test Card:</strong>{" "}
                <span className="mono">4242 4242 4242 4242</span> · Expiry: any future{" "}
                <span className="mono">MM/YY</span> · CVC: <span className="mono">424</span>
              </div>

              {stripePromise ? (
                <Elements stripe={stripePromise} options={{ clientSecret }}>
                  <PaymentForm
                    transferId={lockedTransfer.id}
                    sendAmountMinor={lockedTransfer.sendAmountMinor}
                    sourceCurrency={lockedTransfer.sourceCurrency}
                    onSuccess={handleStripePaymentFinished}
                  />
                </Elements>
              ) : (
                <div className="alert alert-danger">Stripe publishable key is missing.</div>
              )}

              <div className="wizard-actions subtle">
                <button
                  type="button"
                  className="link-btn danger"
                  disabled={submitting}
                  onClick={handleCancelDraft}
                >
                  Cancel transfer before paying
                </button>
              </div>
            </div>
          )}
        </section>
      )}
    </div>
  );
}
