# WiseFlow — Cross-Border & UPI Payment Gateway

A full-stack payment gateway built with **Spring Boot**, **MongoDB**, **React**, and the **Stripe API**.

Instead of building a basic Stripe checkout button, I designed this project around how real money-transfer gateways work end-to-end: **account, residency KYC, and bank/UPI onboarding comes first**, followed by corridor-aware receiver validation, locked mid-market FX quotes, **4-digit UPI PIN** or **Stripe `<PaymentElement />`** authorization, **idempotent request handling**, **HMAC-verified webhooks**, and an **append-only double-entry multi-currency ledger**.

---

## Screenshots

### 1. Account-First Corridor Selection
Users onboard with residency, KYC ID, linked bank details, and UPI handle/PIN before sending any transfer, then select from domestic and cross-border corridors.

![Corridor Selection](docs/screenshots/corridor-selection.jpg)

### 2. Operations Console & Double-Entry Multi-Currency Ledger
Inspect every transfer with `@Version` optimistic lock state, payment method (`UPI` / `STRIPE_CARD`), Stripe/UTR references, partial/full source-currency refunds, and immutable multi-currency accounting entries.

![Operations and Multi-Currency Ledger](docs/screenshots/operations-ledger.jpg)

### 3. Verified Stripe Webhook Audit Log
Verifies incoming `Stripe-Signature` headers on raw payloads, deduplicates `evt_...` event IDs, and logs invalid/forged signature attempts.

![Stripe Webhook Verification Log](docs/screenshots/webhook-audit-log.jpg)

---

## Transfer Architecture

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant React as React Client
    participant API as Spring Boot API
    participant DB as MongoDB
    participant Stripe as Stripe API

    User->>React: 1. Complete Profile (Residency, KYC ID, Bank & UPI PIN)
    React->>API: POST /api/users
    API->>DB: Save UserProfile (masked KYC/account, SHA-256 PIN hash)

    User->>React: 2. Pick Corridor & Enter Receiver Details
    User->>React: 3. Enter Amount (Live Quote / FX Rate Lock)
    React->>API: GET /api/fx/quote
    API-->>React: Fee, mid-market rate & 15-min quote lock

    User->>React: 4. Confirm & Authorize Transfer
    React->>API: POST /api/transfers (+ Idempotency-Key)
    API->>DB: Save TransferOrder & LedgerEntry (TRANSFER_CREATED)

    alt Domestic UPI / UPI PIN Payment
        React->>API: POST /api/transfers/{id}/pay-upi
        API->>DB: Verify PIN hash, record UTR & post ledger entries
    else Stripe Card Payment
        React->>API: POST /api/transfers/{id}/pay
        API->>Stripe: PaymentIntent.create (server-locked sendAmountMinor)
        Stripe-->>React: clientSecret for <PaymentElement />
        User->>Stripe: stripe.confirmPayment()
        React->>API: POST /api/transfers/{id}/verify
        API->>DB: Post SOURCE_CAPTURED, FEE_CHARGED, FX_CONVERTED & PAYOUT_DISPATCHED
        Stripe-->>API: POST /api/webhooks/stripe (Stripe-Signature + evt_... dedupe)
    end
```

---

## Key Engineering Highlights

- **Account-First Onboarding (`UserProfile`):** Collects residency country, mobile/email contact, KYC ID (masked before storage), bank account + IFSC/SWIFT code, and a SHA-256 hashed 4-digit UPI PIN before any transfer amount is requested.
- **UPI Corridor & Country Rules (`IN` & `SG`):**
  - **India → India (`INR → INR`):** Free domestic UPI transfers authorized via 4-digit UPI PIN with instant UTR generation.
  - **India → International (`INR → USD/EUR/GBP/JPY/AUD/CAD/SGD`):** Rejects UPI-only delivery for destinations outside India and Singapore, enforcing receiver bank details (`Bank Name`, `Account/IBAN`, `IFSC/SWIFT`). Singapore supports both bank transfers and `@upisg` handles.
  - **International → India (`Foreign Currency → INR`):** Funded via Stripe `<PaymentElement />` (or Singapore UPI) with delivery to an Indian UPI ID (`name@upipay`) or Indian bank + IFSC.
- **Idempotency & Payload Hash Protection:** `Idempotency-Key` headers paired with SHA-256 request canonicalization return `201 Created` on first submit, `200 OK` on safe retries, and `409 Conflict` if the same key is reused with modified payload fields.
- **15-Minute FX Lock & Zero-Decimal Currency Precision:** Locks quotes server-side for 15 minutes across 8 currencies (`USD`, `INR`, `EUR`, `GBP`, `JPY`, `AUD`, `CAD`, `SGD`), handling zero-decimal `JPY` accurately without cent-scaling bugs.
- **Concurrency-Safe Refunds (`@Version`):** Reserves refundable balances in MongoDB with Spring Data optimistic locking before calling Stripe `Refund.create(...)`, rolling back on failure so simultaneous refund calls cannot over-refund a transfer.
- **Webhook Security:** Validates `Stripe-Signature` on raw payload bytes, persists every valid or rejected callback in `webhook_events`, and deduplicates replayed Stripe `evt_...` IDs.

---

## Tech Stack

- **Backend:** Java 17, Spring Boot 4.1, Spring Data MongoDB, `stripe-java`, Jakarta Validation
- **Database:** MongoDB (`user_profiles`, `transfers`, `ledger_entries`, `idempotency_records`, `webhook_events`)
- **Frontend:** React 19, Vite, Stripe Elements (`@stripe/react-stripe-js`), `qrcode`, `oxlint`
- **Testing & CI:** JUnit 5, Mockito, MockMvc (`@WebMvcTest`), 10-thread MongoDB concurrency integration test, GitHub Actions

---

## Project Structure

```text
stripe_payment_gateway/
├── .github/workflows/ci.yml
├── docs/screenshots/
├── Payment/Payment/
│   ├── pom.xml
│   ├── Dockerfile
│   └── src/
│       ├── main/java/payment_gateway_integration/Payment/
│       │   ├── client/StripeGatewayClient.java
│       │   ├── config/             # CorsConfig, StripeConfig
│       │   ├── controller/         # UserProfileController, TransferController, DashboardController, WebhookController
│       │   ├── dto/                # Request & Response records
│       │   ├── exception/          # GlobalExceptionHandler, ConflictException, ResourceNotFoundException
│       │   ├── model/              # UserProfile, TransferOrder, LedgerEntry, IdempotencyRecord, WebhookEventLog
│       │   ├── repository/         # Spring Data MongoDB repositories
│       │   └── service/            # UserProfileService, FxQuoteService, TransferService, RefundService, WebhookService
│       └── test/java/payment_gateway_integration/Payment/
│           ├── service/            # Unit tests for KYC/UPI, FX quotes, corridor rules, webhooks
│           ├── controller/         # @WebMvcTest validation & HTTP status mapping
│           └── concurrency/        # Multi-threaded @Version refund lock integration test
└── payment-frontend/
    └── src/
        ├── api/paymentApi.js
        ├── utils/currency.js
        ├── components/             # PaymentForm.jsx, LedgerList.jsx, QrShareCard.jsx
        └── pages/                  # ProfilePage.jsx, SendMoneyWizardPage.jsx, TrackTransferPage.jsx, OperationsPage.jsx
```

---

## API Overview

| Method | Endpoint | Description |
| :--- | :--- | :--- |
| `POST` | `/api/users` | Create or update customer profile, KYC, bank details, and UPI handle/PIN |
| `GET` | `/api/users/lookup` | Resolve a registered recipient by UPI ID, email, or mobile number |
| `POST` | `/api/users/demo` | Seed sample profiles across India, Singapore, and the US |
| `GET` | `/api/fx/quote` | Compute transparent fee, mid-market FX conversion, and 15-min quote lock |
| `POST` | `/api/transfers` | Create a corridor-validated transfer (`Idempotency-Key` required) |
| `POST` | `/api/transfers/{id}/pay-upi` | Authorize transfer using sender's 4-digit UPI PIN |
| `POST` | `/api/transfers/{id}/pay` | Initialize or resume Stripe `PaymentIntent` |
| `POST` | `/api/transfers/{id}/verify` | Verify PaymentIntent with Stripe and record ledger settlement |
| `GET` | `/api/transfers/{id}` | Public transfer tracker payload (excludes secrets & full account numbers) |
| `GET` | `/api/dashboard` | Operations KPIs, transfers list, and webhook audit logs |
| `POST` | `/api/dashboard/transfers/{id}/refund` | Optimistic-locked partial or full refund via Stripe |
| `POST` | `/api/webhooks/stripe` | Signature-verified Stripe webhook listener |

---

## Running Locally

### Prerequisites
- Java 17+
- MongoDB running on `localhost:27017`
- Node.js 22+ and npm
- Stripe Test Mode keys (`sk_test_...` and `pk_test_...`)

### 1. Backend
```powershell
cd Payment\Payment
$env:STRIPE_SECRET_KEY="sk_test_your_secret_key"
$env:MONGODB_URI="mongodb://localhost:27017/stripe_gateway"
.\mvnw.cmd spring-boot:run
```

Run backend tests:
```powershell
.\mvnw.cmd test
```

### 2. Frontend
```bash
cd payment-frontend
npm install
npm run dev
```

Lint and build production bundle:
```bash
npm run lint
npm run build
```
