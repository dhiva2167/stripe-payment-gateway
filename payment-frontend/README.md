# Stripe Payment Gateway — Frontend (`payment-frontend`)

React + Vite single-page checkout client for the **Stripe Payment Gateway** project. It collects the payment amount, requests a `PaymentIntent` `clientSecret` from the Spring Boot backend, and renders Stripe's embedded `<PaymentElement />` for payment confirmation.

> For full-stack architecture, backend API docs, Docker setup, and the engineering roadmap, see the root [README.md](../README.md).

---

## How It Works

1. **`src/App.jsx`**
   - Initializes Stripe.js via `loadStripe(...)`.
   - Captures the payment amount in INR (default `500`) and converts it to paise (`amount * 100`).
   - Sends `POST https://stripe-payment-gateway-ra8x.onrender.com/api/create-payment-intent` to obtain a `clientSecret`.
   - Once `clientSecret` is received, mounts `<Elements stripe={stripePromise} options={{ clientSecret }}>` around `<CheckoutForm />`.
2. **`src/CheckoutForm.jsx`**
   - Renders Stripe's `<PaymentElement />`.
   - Submits the payment using `stripe.confirmPayment({ elements, confirmParams: { return_url: "https://stripe-payment-gateway-1.onrender.com" } })`.
   - Displays `result.error.message` inline if Stripe reports a client/card validation error.

---

## Tech Stack

- **React** `19.2.7` & **React DOM** `19.2.7`
- **Vite** `8.1.1` (`@vitejs/plugin-react`)
- **@stripe/stripe-js** `^9.10.0`
- **@stripe/react-stripe-js** `^6.8.0`
- **Oxlint** `^1.71.0`

---

## Directory Layout

```text
payment-frontend/
├── index.html          # HTML shell mounting #root
├── package.json        # Dependencies and npm scripts
├── vite.config.js      # Vite React configuration
├── .oxlintrc.json      # Oxlint configuration
├── public/             # Static SVG assets
└── src/
    ├── main.jsx        # Application entry point
    ├── App.jsx         # Checkout state & PaymentIntent creation
    ├── CheckoutForm.jsx# Stripe PaymentElement & confirmPayment handler
    ├── App.css         # Stylesheet (unused in current checkout view)
    └── index.css       # Base CSS variables (not yet imported in main.jsx)
```

---

## Local Development

```bash
# 1. Install dependencies
npm install

# 2. Start Vite dev server
npm run dev

# 3. Run linter
npm run lint

# 4. Build production bundle (outputs to dist/)
npm run build

# 5. Preview production build
npm run preview
```

### Local Backend Note
Right now, `src/App.jsx` posts directly to the deployed Render backend (`https://stripe-payment-gateway-ra8x.onrender.com/api/create-payment-intent`) and `src/CheckoutForm.jsx` sets `return_url` to `https://stripe-payment-gateway-1.onrender.com`. When developing against a local Spring Boot server (`http://localhost:8080`), update those URLs (or move them into `VITE_*` environment variables alongside updating backend CORS).
