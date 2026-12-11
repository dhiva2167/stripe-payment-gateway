# Stripe Payment Gateway

A full-stack payment processing application built with **Spring Boot**, **React**, and the **Stripe PaymentIntent API**. The backend securely initializes Stripe PaymentIntents using server-side secret keys, while the frontend renders Stripe's embedded `<PaymentElement />` for PCI-compliant card and payment confirmation.

---

## Architecture & Payment Flow

```mermaid
sequenceDiagram
    autonumber
    actor Customer
    participant React as React Frontend (Stripe Elements)
    participant API as Spring Boot Backend
    participant Stripe as Stripe API

    Customer->>React: Enter amount (INR) & click "Continue to Payment"
    React->>API: POST /api/create-payment-intent { amount, currency }
    API->>Stripe: PaymentIntent.create(params) using STRIPE_SECRET_KEY
    Stripe-->>API: PaymentIntent { client_secret }
    API-->>React: 200 OK { clientSecret }
    React->>Customer: Mount <Elements> & <PaymentElement />
    Customer->>React: Enter payment details & submit "Pay Now"
    React->>Stripe: stripe.confirmPayment({ elements, return_url })
    Stripe-->>Customer: Redirect to return_url (or inline error on failure)
```

---

## Implemented Features

- **Stripe PaymentIntent Integration:** Server-side `PaymentIntent` creation via `stripe-java` (`33.0.0`) using environment-injected API credentials.
- **Embedded Stripe Elements Checkout:** Client-side checkout flow using `@stripe/react-stripe-js` and `@stripe/stripe-js` (`<PaymentElement />` + `stripe.confirmPayment`).
- **Centralized Stripe Configuration:** Startup initialization of `Stripe.apiKey` via Spring `@PostConstruct` in `StripeConfig`.
- **Exception Handling:** Captures `StripeException` in `PaymentController` and returns structured JSON error payloads (`ErrorResponse`).
- **Containerized Backend Deployment:** Multi-stage Docker build (`eclipse-temurin:17-jdk` → `eclipse-temurin:17-jre`) configured for Render (`PORT` environment variable support).
- **Live Render Integration:** Frontend configured with CORS and `return_url` aligned to deployed Render services.

---

## Tech Stack

| Layer | Technology | Details |
| :--- | :--- | :--- |
| **Backend** | Java 17, Spring Boot `4.1.0` | `spring-boot-starter-webmvc`, Maven Wrapper (`mvnw`) |
| **Payments SDK (Server)** | `com.stripe:stripe-java` | Version `33.0.0` |
| **Database Driver** | Spring Data MongoDB | `spring-boot-starter-data-mongodb` (dependency configured in `pom.xml`) |
| **Frontend** | React `19.2.7`, Vite `8.1.1` | SPA with `oxlint` (`1.71.0`) for linting |
| **Payments SDK (Client)** | `@stripe/react-stripe-js` `^6.8.0`, `@stripe/stripe-js` `^9.10.0` | Stripe `Elements` and `PaymentElement` |
| **Containerization** | Docker | Multi-stage Temurin 17 build in `Payment/Payment/Dockerfile` |

---

## Project Structure

```text
stripe_payment_gateway/
├── .gitignore
├── README.md
├── Payment/
│   └── Payment/                        # Spring Boot backend
│       ├── Dockerfile                  # Multi-stage JDK 17 -> JRE 17 container build
│       ├── mvnw / mvnw.cmd             # Maven Wrapper
│       ├── pom.xml                     # Dependencies (WebMVC, Stripe Java, MongoDB)
│       └── src/
│           ├── main/
│           │   ├── java/payment_gateway_integration/Payment/
│           │   │   ├── PaymentApplication.java    # Spring Boot entry point
│           │   │   ├── StripeConfig.java          # Initializes Stripe.apiKey on startup
│           │   │   ├── PaymentController.java     # POST /api/create-payment-intent & CORS
│           │   │   ├── PaymentRequest.java        # Request DTO (amount, currency)
│           │   │   ├── PaymentResponse.java       # Response DTO (clientSecret)
│           │   │   ├── ErrorResponse.java         # Error payload DTO
│           │   │   ├── HelloController.java       # Health/sample greeting endpoints
│           │   │   ├── GreetRequest.java          # Sample DTO for /greet-post
│           │   │   └── FrontendController.java    # Sample /payment route
│           │   └── resources/
│           │       ├── application.properties.example
│           │       └── application.properties     # Ignored by Git; reads STRIPE_SECRET_KEY
│           └── test/
│               └── java/payment_gateway_integration/Payment/
│                   └── PaymentApplicationTests.java
└── payment-frontend/                   # React + Vite frontend
    ├── package.json
    ├── vite.config.js
    ├── index.html
    └── src/
        ├── main.jsx                    # React root mount
        ├── App.jsx                     # Amount entry, PaymentIntent fetch, <Elements> wrapper
        └── CheckoutForm.jsx            # <PaymentElement /> & stripe.confirmPayment()
```

---

## API Reference

### Create PaymentIntent

Creates a Stripe `PaymentIntent` and returns the `clientSecret` required by the frontend to mount Stripe Elements.

- **Endpoint:** `POST /api/create-payment-intent`
- **Headers:** `Content-Type: application/json`

**Request Body**

```json
{
  "amount": 50000,
  "currency": "inr"
}
```

> **Note:** `amount` is expected in the currency's smallest unit (for example, `50000` paise = ₹500.00 INR).

**Success Response**

```json
{
  "clientSecret": "pi_xxx_secret_yyy"
}
```

**Error Response (on `StripeException`)**

```json
{
  "error": "Error: <Stripe error message>"
}
```

### Auxiliary Endpoints

- `GET /hello` — Returns `"Hello, World!"`
- `GET /greet?name=<name>` — Returns `"Hello, <name>!"`
- `POST /greet-post` — Accepts `{ "name": "..." }` and returns `"Hello, <name>!"`
- `GET /payment` — Sample controller endpoint returning `"payment"`

---

## Getting Started (Local Development)

### Prerequisites

- **Java 17+** (or compatible JDK supported by the Maven Wrapper)
- **Node.js 18+** and **npm**
- A **Stripe** account with Test Mode API keys (`sk_test_...` and `pk_test_...`)

### 1. Backend Setup (`Payment/Payment`)

1. Navigate to the backend module:
   ```bash
   cd Payment/Payment
   ```
2. Create `src/main/resources/application.properties` from the example template if it does not exist:
   ```properties
   spring.application.name=Payment
   stripe.secret.key=${STRIPE_SECRET_KEY}
   ```
   *(This file is git-ignored at the repository root so secret keys are never committed.)*
3. Export your Stripe test secret key and run the application:

   **Windows (PowerShell):**
   ```powershell
   $env:STRIPE_SECRET_KEY="sk_test_your_secret_key"
   .\mvnw.cmd spring-boot:run
   ```

   **macOS / Linux:**
   ```bash
   export STRIPE_SECRET_KEY=sk_test_your_secret_key
   ./mvnw spring-boot:run
   ```

   The API starts on `http://localhost:8080`.

4. Run backend tests:
   ```bash
   ./mvnw test
   ```

### 2. Frontend Setup (`payment-frontend`)

1. Navigate to the frontend directory:
   ```bash
   cd payment-frontend
   ```
2. Install dependencies:
   ```bash
   npm install
   ```
3. Start the Vite development server:
   ```bash
   npm run dev
   ```
4. Useful frontend scripts:
   ```bash
   npm run lint     # Run oxlint checks
   npm run build    # Create production bundle in dist/
   npm run preview  # Preview production build locally
   ```

> **Local Testing Note:** `PaymentController.java` currently configures `@CrossOrigin` for `https://stripe-payment-gateway-1.onrender.com`, and `App.jsx` / `CheckoutForm.jsx` point to the deployed Render URLs. To test full end-to-end changes locally against `localhost:8080` and `localhost:5173`, temporarily add `http://localhost:5173` to `@CrossOrigin` and point the frontend fetch/return URLs to localhost (or externalize them via environment variables).

---

## Docker & Deployment

The backend includes a multi-stage `Dockerfile` inside `Payment/Payment/`:

```bash
cd Payment/Payment
docker build -t stripe-payment-backend .
docker run -p 8080:8080 -e STRIPE_SECRET_KEY=sk_test_your_secret_key stripe-payment-backend
```

On Render or other PaaS providers, set:
- `STRIPE_SECRET_KEY` — Your Stripe secret key
- `PORT` — Automatically injected by the host (defaults to `8080`)

---

## Security & Current Limitations

- **Secret Key Protection:** `application.properties` is excluded via `.gitignore`, and the backend reads `STRIPE_SECRET_KEY` from the environment rather than committing credentials.
- **PCI Compliance:** Card inputs are collected directly by Stripe's hosted `<PaymentElement />`, keeping raw card data off the application server.
- **Current Baseline Limitations (Planned Upgrades):**
  - Client currently supplies `amount` directly (should be computed server-side from a product catalog).
  - No Stripe webhook handler yet for out-of-band payment confirmation (`payment_intent.succeeded` / `payment_intent.payment_failed`).
  - No idempotency keys or MongoDB order/ledger persistence wired up yet.

---

## Engineering Roadmap

- [x] Core Spring Boot + Stripe `PaymentIntent` backend API
- [x] React + Stripe `<PaymentElement />` checkout flow
- [x] Multi-stage Docker setup & Render deployment configuration
- [ ] **Server-Side Pricing & Validation:** Product catalog, coupon/currency rules, Bean Validation (`@Valid`), and proper HTTP error status codes
- [ ] **Persistence & Idempotency:** MongoDB order state machine, append-only ledger, and idempotency keys to prevent duplicate charges
- [ ] **Verified Stripe Webhooks:** `POST /api/webhooks/stripe` with `Stripe-Signature` verification and event deduplication
- [ ] **Refunds & Reconciliation:** Concurrency-safe partial/full refunds and Stripe-to-DB reconciliation checks
- [ ] **Automated Test Suite:** Unit, webhook signature security, and multi-threaded concurrency tests
- [ ] **Checkout & Ops UI:** Post-payment receipt page, test-card helper drawer, and merchant transaction/webhook inspector dashboard
