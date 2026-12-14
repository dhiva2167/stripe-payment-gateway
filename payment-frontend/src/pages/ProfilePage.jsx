import { useEffect, useState } from "react";
import QRCode from "qrcode";
import { loadDemoProfiles, registerUserProfile } from "../api/paymentApi";
import { CORRIDOR_COUNTRIES, findCountryByCode, supportsUpiInCountry } from "../utils/currency";

const PROFILE_DRAFT_KEY = "wiseflow_profile_form_draft";

function readProfileDraft() {
  try {
    const raw = sessionStorage.getItem(PROFILE_DRAFT_KEY);
    return raw ? JSON.parse(raw) : {};
  } catch {
    return {};
  }
}

/**
 * Screen 1 (Onboarding) & Profile View:
 * Collects personal residency, KYC ID, linked bank account, and UPI handle/PIN
 * BEFORE any money transfer amount is requested.
 */
export default function ProfilePage({
  activeUser,
  profiles,
  onSelectUser,
  onProfilesChanged,
  onContinueToGateway,
}) {
  const [initialDraft] = useState(readProfileDraft);
  const [countryCode, setCountryCode] = useState(initialDraft.countryCode || activeUser?.countryCode || "IN");
  const [fullName, setFullName] = useState(initialDraft.fullName ?? activeUser?.fullName ?? "");
  const [email, setEmail] = useState(initialDraft.email ?? activeUser?.email ?? "");
  const [mobileNumber, setMobileNumber] = useState(
    initialDraft.mobileNumber ?? activeUser?.mobileNumber ?? ""
  );
  const [kycIdType, setKycIdType] = useState(initialDraft.kycIdType || activeUser?.kycIdType || "PAN");
  const [kycIdNumber, setKycIdNumber] = useState(initialDraft.kycIdNumber || "");
  const [bankName, setBankName] = useState(initialDraft.bankName ?? activeUser?.bankName ?? "");
  const [accountNumber, setAccountNumber] = useState(initialDraft.accountNumber || "");
  const [bankRoutingCode, setBankRoutingCode] = useState(
    initialDraft.bankRoutingCode ?? activeUser?.bankRoutingCode ?? ""
  );
  const [upiId, setUpiId] = useState(initialDraft.upiId ?? activeUser?.upiId ?? "");
  const [upiPin, setUpiPin] = useState("");

  const [saving, setSaving] = useState(false);
  const [loadingDemo, setLoadingDemo] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [upiQrUrl, setUpiQrUrl] = useState("");

  const selectedCountry = findCountryByCode(countryCode);
  const canUseUpi = supportsUpiInCountry(countryCode);

  useEffect(() => {
    try {
      sessionStorage.setItem(
        PROFILE_DRAFT_KEY,
        JSON.stringify({
          countryCode,
          fullName,
          email,
          mobileNumber,
          kycIdType,
          kycIdNumber,
          bankName,
          accountNumber,
          bankRoutingCode,
          upiId,
        })
      );
    } catch {
      // Ignore storage quota issues
    }
  }, [
    countryCode,
    fullName,
    email,
    mobileNumber,
    kycIdType,
    kycIdNumber,
    bankName,
    accountNumber,
    bankRoutingCode,
    upiId,
  ]);

  useEffect(() => {
    if (!activeUser?.hasUpiEnabled || !activeUser?.upiId) {
      return undefined;
    }
    const uri = `upi://pay?pa=${encodeURIComponent(activeUser.upiId)}&pn=${encodeURIComponent(activeUser.fullName)}&cu=INR`;
    let cancelled = false;
    QRCode.toDataURL(uri, {
      width: 156,
      margin: 2,
      color: { dark: "#163300", light: "#FFFFFF" },
    })
      .then((url) => {
        if (!cancelled) {
          setUpiQrUrl(url);
        }
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, [activeUser?.hasUpiEnabled, activeUser?.upiId, activeUser?.fullName]);

  function handleCountryChange(nextCode) {
    setCountryCode(nextCode);
    setError("");
    if (nextCode === "IN") {
      setKycIdType("PAN");
    } else if (nextCode === "SG") {
      setKycIdType("NRIC");
    } else if (nextCode === "US") {
      setKycIdType("SSN_LAST4");
    } else {
      setKycIdType("PASSPORT");
    }
    if (!supportsUpiInCountry(nextCode)) {
      setUpiId("");
      setUpiPin("");
    }
  }

  async function handleSubmitProfile(event) {
    event.preventDefault();
    if (saving) {
      return;
    }
    setSaving(true);
    setError("");
    setNotice("");

    try {
      const saved = await registerUserProfile({
        fullName: fullName.trim(),
        email: email.trim(),
        mobileNumber: mobileNumber.trim(),
        countryCode,
        kycIdType,
        kycIdNumber: kycIdNumber.trim(),
        bankName: bankName.trim(),
        accountNumber: accountNumber.trim(),
        bankRoutingCode: bankRoutingCode.trim(),
        upiId: canUseUpi ? upiId.trim() : "",
        upiPin: canUseUpi ? upiPin.trim() : "",
      });

      sessionStorage.removeItem(PROFILE_DRAFT_KEY);
      await onProfilesChanged(saved);
      setKycIdNumber("");
      setAccountNumber("");
      setUpiPin("");
      setNotice(`Account saved for ${saved.fullName} (${saved.residencyCountry}).`);
    } catch (err) {
      setError(err.message || "Could not save profile.");
    } finally {
      setSaving(false);
    }
  }

  async function handleLoadDemos() {
    if (loadingDemo) {
      return;
    }
    setLoadingDemo(true);
    setError("");
    try {
      const users = await loadDemoProfiles();
      const preferred = users.find((u) => u.countryCode === "IN") || users[0] || null;
      await onProfilesChanged(preferred);
      setNotice("Demo accounts ready (India, Singapore & USA · Demo UPI PIN: 1234).");
    } catch (err) {
      setError(err.message || "Could not load demo accounts.");
    } finally {
      setLoadingDemo(false);
    }
  }

  return (
    <div className="profile-shell">
      {!activeUser && (
        <div className="welcome-banner">
          <div>
            <span className="eyebrow">STEP 1 · ACCOUNT, BANK & UPI SETUP</span>
            <h1>Create your payment profile before sending money</h1>
            <p className="muted-copy">
              Just like PhonePe, GPay, and Wise, we verify your residency, KYC ID, and bank account first.
              UPI handles unlock automatically for India and Singapore residents.
            </p>
          </div>
          <button
            type="button"
            className="btn-wise-secondary"
            disabled={loadingDemo}
            onClick={handleLoadDemos}
          >
            {loadingDemo ? "Loading demo users..." : "Load demo users (IN / SG / US)"}
          </button>
        </div>
      )}

      <div className="profile-grid">
        <section className="wise-card">
          <div className="card-header row-between">
            <div>
              <h2>{activeUser ? "Create or update gateway profile" : "Register account & bank details"}</h2>
              <p className="muted-copy">
                Home currency ({selectedCountry.currency.toUpperCase()}) is set automatically from residency.
              </p>
            </div>
            {activeUser && (
              <button type="button" className="btn-wise-primary" onClick={onContinueToGateway}>
                Go to Send & Receive →
              </button>
            )}
          </div>

          <form className="form-grid" onSubmit={handleSubmitProfile}>
            <div className="two-col">
              <div className="field-group">
                <label htmlFor="prof-country">Residency Country</label>
                <select
                  id="prof-country"
                  className="wise-input"
                  value={countryCode}
                  onChange={(e) => handleCountryChange(e.target.value)}
                >
                  {CORRIDOR_COUNTRIES.map((c) => (
                    <option key={c.countryCode} value={c.countryCode}>
                      {c.countryName} ({c.currency.toUpperCase()}) {c.supportsUpi ? "· UPI Supported" : ""}
                    </option>
                  ))}
                </select>
              </div>

              <div className="field-group">
                <label htmlFor="prof-name">Full Legal Name</label>
                <input
                  id="prof-name"
                  type="text"
                  required
                  className="wise-input"
                  placeholder="e.g. Arjun Mehta"
                  value={fullName}
                  onChange={(e) => setFullName(e.target.value)}
                />
              </div>
            </div>

            <div className="two-col">
              <div className="field-group">
                <label htmlFor="prof-email">Email Address</label>
                <input
                  id="prof-email"
                  type="email"
                  required
                  className="wise-input"
                  placeholder="e.g. arjun@email.com"
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                />
              </div>

              <div className="field-group">
                <label htmlFor="prof-mobile">Mobile Number</label>
                <input
                  id="prof-mobile"
                  type="text"
                  required
                  className="wise-input mono"
                  placeholder="e.g. 9876543210"
                  value={mobileNumber}
                  onChange={(e) => setMobileNumber(e.target.value)}
                />
              </div>
            </div>

            <div className="section-divider">KYC Identity Verification</div>

            <div className="two-col">
              <div className="field-group">
                <label htmlFor="prof-kyc-type">KYC ID Type</label>
                <select
                  id="prof-kyc-type"
                  className="wise-input"
                  value={kycIdType}
                  onChange={(e) => setKycIdType(e.target.value)}
                >
                  <option value="PAN">PAN Card (India)</option>
                  <option value="AADHAAR">Aadhaar Last 4 (India)</option>
                  <option value="NRIC">NRIC / FIN (Singapore)</option>
                  <option value="PASSPORT">Passport</option>
                  <option value="SSN_LAST4">SSN / Tax ID</option>
                </select>
              </div>

              <div className="field-group">
                <label htmlFor="prof-kyc-num">KYC ID Number</label>
                <input
                  id="prof-kyc-num"
                  type="text"
                  required
                  className="wise-input mono"
                  placeholder="Stored masked (e.g. *******34F)"
                  value={kycIdNumber}
                  onChange={(e) => setKycIdNumber(e.target.value)}
                />
              </div>
            </div>

            <div className="section-divider">Linked Bank Account</div>

            <div className="field-group">
              <label htmlFor="prof-bank">Bank Name</label>
              <input
                id="prof-bank"
                type="text"
                required
                className="wise-input"
                placeholder={countryCode === "IN" ? "e.g. HDFC Bank or State Bank of India" : "e.g. Chase Bank or DBS"}
                value={bankName}
                onChange={(e) => setBankName(e.target.value)}
              />
            </div>

            <div className="two-col">
              <div className="field-group">
                <label htmlFor="prof-acc">Account Number / IBAN</label>
                <input
                  id="prof-acc"
                  type="text"
                  required
                  className="wise-input mono"
                  placeholder="Stored masked as ****1234"
                  value={accountNumber}
                  onChange={(e) => setAccountNumber(e.target.value)}
                />
              </div>

              <div className="field-group">
                <label htmlFor="prof-code">
                  {countryCode === "IN" ? "IFSC Code" : "SWIFT / BIC / Routing Code"}
                </label>
                <input
                  id="prof-code"
                  type="text"
                  required
                  className="wise-input mono"
                  placeholder={countryCode === "IN" ? "e.g. HDFC0001234" : "e.g. CHASUS33"}
                  value={bankRoutingCode}
                  onChange={(e) => setBankRoutingCode(e.target.value)}
                />
              </div>
            </div>

            <div className="section-divider">UPI Handle & 4-Digit PIN</div>

            {canUseUpi ? (
              <div className="upi-setup-box">
                <p className="field-hint">
                  UPI is supported in {selectedCountry.countryName}. Choose your handle and 4-digit PIN for PhonePe/GPay-style payments.
                </p>
                <div className="two-col">
                  <div className="field-group">
                    <label htmlFor="prof-upi">UPI Handle (optional auto-fill)</label>
                    <input
                      id="prof-upi"
                      type="text"
                      className="wise-input mono"
                      placeholder={countryCode === "SG" ? "e.g. name@upisg" : "e.g. arjun@upipay"}
                      value={upiId}
                      onChange={(e) => setUpiId(e.target.value)}
                    />
                  </div>
                  <div className="field-group">
                    <label htmlFor="prof-pin">4-Digit UPI PIN</label>
                    <input
                      id="prof-pin"
                      type="password"
                      maxLength={4}
                      className="wise-input mono"
                      placeholder="4 digits (hashed with SHA-256)"
                      value={upiPin}
                      onChange={(e) => setUpiPin(e.target.value)}
                    />
                  </div>
                </div>
              </div>
            ) : (
              <div className="honest-note">
                <strong>No UPI handle needed for {selectedCountry.countryName}:</strong> UPI works only in{" "}
                <strong>India and Singapore</strong>. Your account links directly via bank account & Stripe Card.
              </div>
            )}

            {error && <div className="alert alert-danger">{error}</div>}
            {notice && <div className="alert alert-info">{notice}</div>}

            <button type="submit" className="btn-wise-primary btn-block" disabled={saving}>
              {saving ? "Saving account & bank profile..." : "Save Profile & Unlock Payments"}
            </button>
          </form>
        </section>

        <aside className="profile-side">
          {activeUser && (
            <section className="wise-card">
              <div className="row-between">
                <div>
                  <span className="eyebrow">ACTIVE ACCOUNT</span>
                  <h3>{activeUser.fullName}</h3>
                </div>
                <span className="status-pill tone-success">KYC Verified</span>
              </div>

              <div className="summary-sheet compact">
                <div className="summary-row">
                  <span>Residency</span>
                  <strong>
                    {activeUser.residencyCountry} ({activeUser.homeCurrency.toUpperCase()})
                  </strong>
                </div>
                <div className="summary-row">
                  <span>{activeUser.kycIdType}</span>
                  <span className="mono">{activeUser.kycIdMasked}</span>
                </div>
                <div className="summary-row">
                  <span>Linked Bank</span>
                  <span>{activeUser.bankName}</span>
                </div>
                <div className="summary-row">
                  <span>Account / Code</span>
                  <span className="mono">
                    {activeUser.accountNumberMasked} · {activeUser.bankRoutingCode}
                  </span>
                </div>
                <div className="summary-row">
                  <span>UPI Handle</span>
                  <strong className="mono">
                    {activeUser.hasUpiEnabled ? activeUser.upiId : "Not enabled (Bank/Card only)"}
                  </strong>
                </div>
                {activeUser.hasUpiEnabled && activeUser.email?.includes("@demo.") && (
                  <div className="summary-row">
                    <span>Demo UPI PIN</span>
                    <strong className="mono">1234</strong>
                  </div>
                )}
              </div>

              {activeUser.hasUpiEnabled && upiQrUrl && (
                <div className="my-qr-box">
                  <img src={upiQrUrl} alt={`UPI QR for ${activeUser.upiId}`} />
                  <div>
                    <div className="ledger-title">My Receive UPI QR</div>
                    <p className="muted-copy mono">{activeUser.upiId}</p>
                    <p className="field-hint">Anyone in India/Singapore can send to this UPI handle.</p>
                  </div>
                </div>
              )}

              <div className="wizard-actions">
                <button type="button" className="btn-wise-primary btn-block" onClick={onContinueToGateway}>
                  Send Money Now →
                </button>
              </div>
            </section>
          )}

          <section className="wise-card">
            <div className="row-between card-header">
              <div>
                <h3>Switch Registered User</h3>
                <p className="muted-copy">Test sending from India or from abroad.</p>
              </div>
              <button
                type="button"
                className="link-btn"
                disabled={loadingDemo}
                onClick={handleLoadDemos}
              >
                {loadingDemo ? "Loading..." : "+ Demo Accounts"}
              </button>
            </div>

            {profiles.length === 0 ? (
              <p className="muted-copy">
                No accounts registered yet. Fill the form or click “+ Demo Accounts”.
              </p>
            ) : (
              <div className="account-switcher-list">
                {profiles.map((user) => {
                  const isCurrent = activeUser?.id === user.id;
                  return (
                    <button
                      key={user.id}
                      type="button"
                      className={`account-tile ${isCurrent ? "active" : ""}`}
                      onClick={() => onSelectUser(user)}
                    >
                      <div className="row-between">
                        <strong>{user.fullName}</strong>
                        <span className="status-pill tone-neutral">
                          {user.countryCode} · {user.homeCurrency.toUpperCase()}
                        </span>
                      </div>
                      <div className="account-sub muted-copy">
                        <span>{user.bankName} {user.accountNumberMasked}</span>
                        {user.upiId && (
                          <span className="mono">
                            {user.upiId}
                            {user.email?.includes("@demo.") ? " · PIN: 1234" : ""}
                          </span>
                        )}
                      </div>
                    </button>
                  );
                })}
              </div>
            )}
          </section>
        </aside>
      </div>
    </div>
  );
}
