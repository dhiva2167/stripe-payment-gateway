package payment_gateway_integration.Payment.service;

import com.stripe.exception.SignatureVerificationException;
import com.stripe.model.Charge;
import com.stripe.model.Event;
import com.stripe.model.EventDataObjectDeserializer;
import com.stripe.model.PaymentIntent;
import com.stripe.model.StripeObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import payment_gateway_integration.Payment.client.StripeGatewayClient;
import payment_gateway_integration.Payment.model.TransferOrder;
import payment_gateway_integration.Payment.model.WebhookEventLog;
import payment_gateway_integration.Payment.repository.TransferOrderRepository;
import payment_gateway_integration.Payment.repository.WebhookEventRepository;

import java.time.Instant;
import java.util.Map;

/**
 * Verifies Stripe webhook signatures on raw request bodies and deduplicates Stripe event IDs.
 */
@Service
public class WebhookService {

    private final StripeGatewayClient stripeClient;
    private final WebhookEventRepository webhookEventRepository;
    private final TransferOrderRepository transferRepository;
    private final TransferService transferService;
    private final RefundService refundService;
    private final String webhookSecret;

    @Autowired
    public WebhookService(
            StripeGatewayClient stripeClient,
            WebhookEventRepository webhookEventRepository,
            TransferOrderRepository transferRepository,
            TransferService transferService,
            RefundService refundService,
            @Value("${stripe.webhook.secret:}") String webhookSecret
    ) {
        this.stripeClient = stripeClient;
        this.webhookEventRepository = webhookEventRepository;
        this.transferRepository = transferRepository;
        this.transferService = transferService;
        this.refundService = refundService;
        this.webhookSecret = webhookSecret != null ? webhookSecret.trim() : "";
    }

    public Map<String, Object> processWebhook(String rawPayload, String sigHeader) {
        if (sigHeader == null || sigHeader.isBlank()) {
            logAudit(null, "unknown", null, false, "SIGNATURE_MISSING", "Missing Stripe-Signature header");
            throw new IllegalArgumentException("Missing Stripe-Signature header");
        }
        if (webhookSecret.isBlank()) {
            logAudit(null, "unknown", null, false, "SIGNATURE_REJECTED",
                    "Webhook signature verification failed (stripe.webhook.secret is not configured)");
            throw new IllegalArgumentException("Webhook signature could not be verified");
        }

        Event event;
        try {
            event = stripeClient.constructWebhookEvent(rawPayload, sigHeader, webhookSecret);
        } catch (SignatureVerificationException ex) {
            logAudit(null, "unknown", null, false, "SIGNATURE_INVALID", "Invalid Stripe-Signature: " + ex.getMessage());
            throw new IllegalArgumentException("Invalid Stripe-Signature header");
        }

        String eventId = event.getId();
        String eventType = event.getType();

        if (eventId != null && webhookEventRepository.existsByStripeEventId(eventId)) {
            return Map.of(
                    "received", true,
                    "duplicate", true,
                    "eventId", eventId,
                    "eventType", eventType
            );
        }

        StripeObject stripeObject = extractStripeObject(event);
        String transferId = null;
        String outcome = "IGNORED";
        String message = "Unhandled Stripe event type: " + eventType;

        if ("payment_intent.succeeded".equals(eventType) && stripeObject instanceof PaymentIntent pi) {
            TransferOrder order = transferRepository.findByStripePaymentIntentId(pi.getId()).orElse(null);
            if (order != null) {
                transferService.markCollectedAndDispatched(order, pi.getId(), "Stripe webhook " + eventId);
                transferId = order.getId();
                outcome = "PROCESSED";
                message = "Source payment collected and multi-currency ledger posted";
            } else {
                outcome = "ORPHAN_EVENT";
                message = "No transfer matched PaymentIntent " + pi.getId();
            }
        } else if ("payment_intent.payment_failed".equals(eventType) && stripeObject instanceof PaymentIntent pi) {
            TransferOrder order = transferRepository.findByStripePaymentIntentId(pi.getId()).orElse(null);
            if (order != null) {
                String error = pi.getLastPaymentError() != null ? pi.getLastPaymentError().getMessage() : "Payment failed";
                transferService.markPaymentFailed(order, pi.getId(), error);
                transferId = order.getId();
                outcome = "PROCESSED";
                message = "Recorded card failure: " + error;
            }
        } else if ("charge.refunded".equals(eventType) && stripeObject instanceof Charge charge) {
            TransferOrder order = charge.getPaymentIntent() != null
                    ? transferRepository.findByStripePaymentIntentId(charge.getPaymentIntent()).orElse(null)
                    : null;
            if (order != null && charge.getAmountRefunded() != null) {
                refundService.syncRefundFromWebhook(order, charge.getAmountRefunded(), charge.getId());
                transferId = order.getId();
                outcome = "PROCESSED";
                message = "Synced refund amount " + charge.getAmountRefunded() + " minor units";
            }
        }

        logAudit(eventId, eventType, transferId, true, outcome, message);
        return Map.of(
                "received", true,
                "duplicate", false,
                "eventId", eventId != null ? eventId : "",
                "eventType", eventType,
                "outcome", outcome
        );
    }

    private StripeObject extractStripeObject(Event event) {
        EventDataObjectDeserializer deserializer = event.getDataObjectDeserializer();
        return deserializer.getObject().orElseGet(() -> {
            try {
                return deserializer.deserializeUnsafe();
            } catch (Exception ignored) {
                return null;
            }
        });
    }

    private void logAudit(
            String stripeEventId,
            String eventType,
            String transferId,
            boolean signatureValid,
            String outcome,
            String message
    ) {
        WebhookEventLog log = new WebhookEventLog();
        log.setStripeEventId(stripeEventId);
        log.setEventType(eventType);
        log.setTransferId(transferId);
        log.setSignatureValid(signatureValid);
        log.setOutcome(outcome);
        log.setMessage(message);
        log.setReceivedAt(Instant.now());
        webhookEventRepository.save(log);
    }
}
