# WiseFlow — Account-First UPI & International Payment Gateway

A full-stack **UPI & Cross-Border Payment Gateway** built with **Spring Boot**, **MongoDB**, **React**, and the **Stripe API** — written in clear, beginner-readable code.

Users complete **Account, KYC, Bank & UPI Profile Setup first** before sending or receiving any amount, and choose across **India → India (UPI)**, **India → International**, and **International → India** corridors.

> **UPI & Banking Rule:** UPI works only in **India and Singapore**. International sends to any other country enforce full receiver bank account details (`Bank Name`, `Account/IBAN`, `IFSC/SWIFT`). Stripe Test Mode collects card charges; local payouts are recorded in our double-entry ledger.

---

## Screen-by-Screen Payment Flow

1. **Screen 1 — Create Profile, KYC & Bank Link (`/` / `ProfilePage.jsx`):** Collects residency country, legal name, email, phone, masked KYC ID (`PAN`, `NRIC`, `SSN`, `Passport`), linked bank account (`****1234`), IFSC/SWIFT code, and (for India/Singapore) UPI handle + SHA-256 hashed 4-digit UPI PIN.
2. **Screen 2 — Choose Payment Corridor (`SendMoneyWizardPage.jsx` Step 1):** Shows active account bar and corridor options (**India → India UPI**, **India → International**, **International → India**).
3. **Screen 3 — Receiver Details (`SendMoneyWizardPage.jsx` Step 2):** Supports registered user lookup by UPI ID / phone, allows UPI in India/Singapore, and requires full bank details abroad.
4. **Screen 4 — Enter Amount & Live FX Breakdown (`SendMoneyWizardPage.jsx` Step 3):** Domestic India UPI charges `₹0` fee; cross-border applies `0.65%` transparent fee and 15-minute FX rate lock.
5. **Screen 5 — Authorize & Pay (`SendMoneyWizardPage.jsx` Step 4):** Authorizes with 4-digit **UPI PIN** (`POST /api/transfers/{id}/pay-upi`) or **Stripe `<PaymentElement />`** (`POST /api/transfers/{id}/pay`).
6. **Screen 6 — Live Tracker, QR Share & Operations Ledger (`TrackTransferPage.jsx`, `OperationsPage.jsx`):** Generates UTR / Stripe receipt, QR link, double-entry multi-currency ledger, `@Version`-locked refunds, and webhook verification audit logs.

---

## API Reference

| Method | Endpoint | Purpose |
| :--- | :--- | :--- |
| `POST` | `/api/users` | Create/update account with KYC, bank details & UPI handle/PIN |
| `GET` | `/api/users` | List registered gateway profiles |
| `GET` | `/api/users/lookup` | Find recipient by UPI ID, email, or mobile number |
| `POST` | `/api/users/demo` | Load demo users across India, Singapore, and the US |
| `GET` | `/api/fx/quote` | Calculate live FX or ₹0 domestic INR quote |
| `POST` | `/api/transfers` | Create corridor-validated transfer (`Idempotency-Key` required) |
| `POST` | `/api/transfers/{id}/pay-upi` | Authorize transfer with sender's 4-digit UPI PIN |
| `POST` | `/api/transfers/{id}/pay` | Create/resume Stripe `PaymentIntent` for card checkout |
| `POST` | `/api/transfers/{id}/verify` | Verify card payment status with Stripe and post ledger |
| `GET` | `/api/dashboard` | KPIs, transfers, and webhook audit log |
| `POST` | `/api/dashboard/transfers/{id}/refund` | Optimistic-locked (`@Version`) refund via Stripe |
| `POST` | `/api/webhooks/stripe` | Signature-verified Stripe webhook receiver |

---

## Running Tests & Dev Servers

```powershell
# Backend tests (unit, web, 10-thread concurrency)
cd Payment\Payment
.\mvnw.cmd test

# Frontend lint & production build
cd ..\..\payment-frontend
npm run lint
npm run build
```
