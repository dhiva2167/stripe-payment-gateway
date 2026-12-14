package payment_gateway_integration.Payment.client;

import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.Event;
import com.stripe.model.PaymentIntent;
import com.stripe.model.Refund;
import com.stripe.net.RequestOptions;
import com.stripe.net.Webhook;
import com.stripe.param.PaymentIntentCreateParams;
import com.stripe.param.RefundCreateParams;
import org.springframework.stereotype.Component;

/**
 * Wraps Stripe's static Java SDK methods inside a normal Spring bean.
 * Why: In unit tests, we can easily mock this bean instead of calling real Stripe servers.
 */
@Component
public class StripeGatewayClient {

    public PaymentIntent createPaymentIntent(
            long amountMinor,
            String currency,
            String transferId,
            String purpose,
            String idempotencyKey
    ) throws StripeException {
        PaymentIntentCreateParams params = PaymentIntentCreateParams.builder()
                .setAmount(amountMinor)
                .setCurrency(currency)
                .setDescription(purpose)
                .putMetadata("transferId", transferId)
                .build();

        // Idempotency-Key ensures Stripe never creates a duplicate PaymentIntent on retry.
        RequestOptions options = RequestOptions.builder()
                .setIdempotencyKey(idempotencyKey)
                .build();

        return PaymentIntent.create(params, options);
    }

    public PaymentIntent retrievePaymentIntent(String paymentIntentId) throws StripeException {
        return PaymentIntent.retrieve(paymentIntentId);
    }

    public Refund createRefund(
            String paymentIntentId,
            long amountMinor,
            String reason,
            String idempotencyKey
    ) throws StripeException {
        RefundCreateParams.Builder builder = RefundCreateParams.builder()
                .setPaymentIntent(paymentIntentId)
                .setAmount(amountMinor)
                .setReason(RefundCreateParams.Reason.REQUESTED_BY_CUSTOMER);

        if (reason != null && !reason.isBlank()) {
            builder.putMetadata("merchantReason", reason.trim());
        }

        RequestOptions options = RequestOptions.builder()
                .setIdempotencyKey(idempotencyKey)
                .build();

        return Refund.create(builder.build(), options);
    }

    public Event constructWebhookEvent(String rawPayload, String sigHeader, String webhookSecret)
            throws SignatureVerificationException {
        return Webhook.constructEvent(rawPayload, sigHeader, webhookSecret);
    }
}
