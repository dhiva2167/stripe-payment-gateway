package payment_gateway_integration.Payment.service;

import com.stripe.exception.SignatureVerificationException;
import com.stripe.model.Event;
import com.stripe.model.EventDataObjectDeserializer;
import com.stripe.model.PaymentIntent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import payment_gateway_integration.Payment.client.StripeGatewayClient;
import payment_gateway_integration.Payment.model.TransferOrder;
import payment_gateway_integration.Payment.model.WebhookEventLog;
import payment_gateway_integration.Payment.repository.TransferOrderRepository;
import payment_gateway_integration.Payment.repository.WebhookEventRepository;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WebhookServiceTest {

    @Mock
    private StripeGatewayClient stripeClient;
    @Mock
    private WebhookEventRepository webhookEventRepository;
    @Mock
    private TransferOrderRepository transferRepository;
    @Mock
    private TransferService transferService;
    @Mock
    private RefundService refundService;

    private WebhookService webhookService;

    @BeforeEach
    void setUp() {
        webhookService = new WebhookService(
                stripeClient,
                webhookEventRepository,
                transferRepository,
                transferService,
                refundService,
                "whsec_test_secret"
        );
    }

    @Test
    void logsInvalidSignatureAndThrowsBadRequest() throws Exception {
        when(stripeClient.constructWebhookEvent("{}", "t=1,v1=bad", "whsec_test_secret"))
                .thenThrow(new SignatureVerificationException("No signatures found matching", "t=1,v1=bad"));

        assertThrows(IllegalArgumentException.class,
                () -> webhookService.processWebhook("{}", "t=1,v1=bad"));

        ArgumentCaptor<WebhookEventLog> logCaptor = ArgumentCaptor.forClass(WebhookEventLog.class);
        verify(webhookEventRepository).save(logCaptor.capture());
        assertFalse(logCaptor.getValue().isSignatureValid());
        assertEquals("SIGNATURE_INVALID", logCaptor.getValue().getOutcome());
        verify(transferService, never()).markCollectedAndDispatched(any(), any(), any());
    }

    @Test
    void processesValidPaymentSucceededWebhookAndDeduplicatesReplay() throws Exception {
        Event event = mock(Event.class);
        EventDataObjectDeserializer deserializer = mock(EventDataObjectDeserializer.class);
        PaymentIntent pi = mock(PaymentIntent.class);

        when(stripeClient.constructWebhookEvent("payload", "sig", "whsec_test_secret")).thenReturn(event);
        when(event.getId()).thenReturn("evt_123");
        when(event.getType()).thenReturn("payment_intent.succeeded");
        when(event.getDataObjectDeserializer()).thenReturn(deserializer);
        when(deserializer.getObject()).thenReturn(Optional.of(pi));
        when(pi.getId()).thenReturn("pi_999");

        TransferOrder order = new TransferOrder();
        order.setId("trf_w1");
        when(webhookEventRepository.existsByStripeEventId("evt_123")).thenReturn(false);
        when(transferRepository.findByStripePaymentIntentId("pi_999")).thenReturn(Optional.of(order));

        Map<String, Object> result = webhookService.processWebhook("payload", "sig");
        assertEquals(false, result.get("duplicate"));
        assertEquals("PROCESSED", result.get("outcome"));
        verify(transferService).markCollectedAndDispatched(order, "pi_999", "Stripe webhook evt_123");

        // Replaying the same Stripe event ID returns duplicate=true and skips transferService
        when(webhookEventRepository.existsByStripeEventId("evt_123")).thenReturn(true);
        Map<String, Object> replay = webhookService.processWebhook("payload", "sig");
        assertTrue((Boolean) replay.get("duplicate"));
    }
}
