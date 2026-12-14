package payment_gateway_integration.Payment.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import payment_gateway_integration.Payment.dto.response.CorridorResponse;
import payment_gateway_integration.Payment.dto.response.PublicTransferResponse;
import payment_gateway_integration.Payment.exception.ConflictException;
import payment_gateway_integration.Payment.exception.ResourceNotFoundException;
import payment_gateway_integration.Payment.model.CorridorType;
import payment_gateway_integration.Payment.model.TransferStatus;
import payment_gateway_integration.Payment.service.FxQuoteService;
import payment_gateway_integration.Payment.service.TransferService;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(TransferController.class)
class TransferControllerWebTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private FxQuoteService fxQuoteService;

    @MockitoBean
    private TransferService transferService;

    @Test
    void returnsSupportedCorridors() throws Exception {
        when(fxQuoteService.getSupportedCorridors()).thenReturn(new CorridorResponse(
                List.of(new CorridorResponse.CountryCurrency("IN", "India", "inr", "Indian Rupee", "IN")),
                Map.of("inr", new BigDecimal("84.5000"))
        ));

        mockMvc.perform(get("/api/fx/corridors"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.countries[0].currency").value("inr"));
    }

    @Test
    void createsTransferAndSupportsUpiPinAuthorization() throws Exception {
        String payload = """
                {
                  "senderUserId": "usr_in_1",
                  "senderName": "Arjun Mehta",
                  "senderCountry": "India",
                  "corridorType": "INDIA_DOMESTIC_UPI",
                  "recipientName": "Priya Nair",
                  "recipientCountry": "India",
                  "recipientDeliveryRail": "UPI",
                  "recipientUpiId": "priya@upipay",
                  "purpose": "Family Support",
                  "sourceCurrency": "inr",
                  "targetCurrency": "inr",
                  "sendAmount": 500.00
                }
                """;

        PublicTransferResponse created = sampleResponse("trf_web1", TransferStatus.AWAITING_PAYMENT, null, false);
        PublicTransferResponse paid = sampleResponse("trf_web1", TransferStatus.PAYOUT_COMPLETED, "UTR1234567890", false);

        when(transferService.createTransfer(any(), eq("key-123"))).thenReturn(created);
        when(transferService.payWithUpi("trf_web1", "1234")).thenReturn(paid);

        mockMvc.perform(post("/api/transfers")
                        .header("Idempotency-Key", "key-123")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("trf_web1"))
                .andExpect(jsonPath("$.corridorType").value("INDIA_DOMESTIC_UPI"));

        mockMvc.perform(post("/api/transfers/trf_web1/pay-upi")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"upiPin\":\"1234\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAYOUT_COMPLETED"))
                .andExpect(jsonPath("$.upiTransactionRef").value("UTR1234567890"));
    }

    @Test
    void mapsValidationNotFoundAndConflictErrorsCleanly() throws Exception {
        String invalidPayload = """
                {
                  "senderName": "",
                  "senderCountry": "IN",
                  "recipientName": "",
                  "recipientCountry": "US",
                  "purpose": "Test",
                  "sourceCurrency": "inr",
                  "targetCurrency": "usd",
                  "sendAmount": -10
                }
                """;

        mockMvc.perform(post("/api/transfers")
                        .header("Idempotency-Key", "bad")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        when(transferService.getPublicTransfer("trf_missing"))
                .thenThrow(new ResourceNotFoundException("Transfer not found"));
        mockMvc.perform(get("/api/transfers/trf_missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        when(transferService.startPayment("trf_expired"))
                .thenThrow(new ConflictException("Quote expired"));
        mockMvc.perform(post("/api/transfers/trf_expired/pay"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    private PublicTransferResponse sampleResponse(String id, TransferStatus status, String utr, boolean replay) {
        return new PublicTransferResponse(
                id,
                "usr_in_1",
                "Arjun Mehta",
                "India",
                "arjun@upipay",
                CorridorType.INDIA_DOMESTIC_UPI,
                utr != null ? "UPI" : null,
                "Priya Nair",
                "India",
                "UPI",
                null,
                "UPI:priya@upipay",
                null,
                "priya@upipay",
                utr,
                "Family Support",
                "inr",
                "inr",
                50_000L,
                0L,
                50_000L,
                50_000L,
                new BigDecimal("1.000000"),
                Instant.now().plusSeconds(900),
                0L,
                status,
                null,
                Instant.now(),
                replay
        );
    }
}
