import { useState } from "react";
import { PaymentElement, useElements, useStripe } from "@stripe/react-stripe-js";
import { formatMinorAmount } from "../utils/currency";

/**
 * Embedded Stripe card element inside Review & Pay.
 * Supports 3D Secure redirects back to /?track=<transferId>&verify=1 and instant completion.
 */
export default function PaymentForm({ transferId, sendAmountMinor, sourceCurrency, onSuccess }) {
  const stripe = useStripe();
  const elements = useElements();
  const [submitting, setSubmitting] = useState(false);
  const [errorMessage, setErrorMessage] = useState("");

  async function handleSubmit(event) {
    event.preventDefault();
    if (!stripe || !elements || submitting) {
      return;
    }

    setSubmitting(true);
    setErrorMessage("");

    const returnUrl = `${window.location.origin}/?track=${encodeURIComponent(transferId)}&verify=1`;
    const { error, paymentIntent } = await stripe.confirmPayment({
      elements,
      confirmParams: { return_url: returnUrl },
      redirect: "if_required",
    });

    if (error) {
      setErrorMessage(error.message || "Payment authorization could not be completed.");
      setSubmitting(false);
      return;
    }

    if (paymentIntent) {
      await onSuccess();
    }
    setSubmitting(false);
  }

  return (
    <form className="stripe-form" onSubmit={handleSubmit}>
      <PaymentElement />

      {errorMessage && (
        <div className="alert alert-danger" role="alert">
          {errorMessage}
        </div>
      )}

      <button type="submit" className="btn-wise-primary btn-block" disabled={!stripe || submitting}>
        {submitting
          ? "Authorizing card with Stripe..."
          : `Pay ${formatMinorAmount(sendAmountMinor, sourceCurrency)} now`}
      </button>
    </form>
  );
}
