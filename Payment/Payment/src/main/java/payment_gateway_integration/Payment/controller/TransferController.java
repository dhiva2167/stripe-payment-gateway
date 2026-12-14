package payment_gateway_integration.Payment.controller;

import com.stripe.exception.StripeException;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import payment_gateway_integration.Payment.dto.request.CreateTransferRequest;
import payment_gateway_integration.Payment.dto.request.UpiPaymentRequest;
import payment_gateway_integration.Payment.dto.response.CorridorResponse;
import payment_gateway_integration.Payment.dto.response.FxQuoteResponse;
import payment_gateway_integration.Payment.dto.response.PublicTransferResponse;
import payment_gateway_integration.Payment.dto.response.StartPaymentResponse;
import payment_gateway_integration.Payment.service.FxQuoteService;
import payment_gateway_integration.Payment.service.TransferService;

import java.math.BigDecimal;

/**
 * Customer-facing endpoints for FX quotes, step-by-step international transfers,
 * Stripe Elements payment initialization, quote refresh, and live tracking.
 */
@RestController
@RequestMapping("/api")
public class TransferController {

    private final FxQuoteService fxQuoteService;
    private final TransferService transferService;

    public TransferController(FxQuoteService fxQuoteService, TransferService transferService) {
        this.fxQuoteService = fxQuoteService;
        this.transferService = transferService;
    }

    @GetMapping("/fx/corridors")
    public CorridorResponse getCorridors() {
        return fxQuoteService.getSupportedCorridors();
    }

    @GetMapping("/fx/quote")
    public FxQuoteResponse getQuote(
            @RequestParam String source,
            @RequestParam String target,
            @RequestParam(required = false) BigDecimal sendAmount,
            @RequestParam(required = false) BigDecimal receiveAmount
    ) {
        return fxQuoteService.calculateQuote(source, target, sendAmount, receiveAmount);
    }

    @PostMapping("/transfers")
    public ResponseEntity<PublicTransferResponse> createTransfer(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateTransferRequest request
    ) {
        PublicTransferResponse created = transferService.createTransfer(request, idempotencyKey);
        HttpStatus status = created.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(created);
    }

    @GetMapping("/transfers/{id}")
    public PublicTransferResponse getPublicTransfer(@PathVariable String id) {
        return transferService.getPublicTransfer(id);
    }

    @PostMapping("/transfers/{id}/refresh-quote")
    public PublicTransferResponse refreshQuote(@PathVariable String id) {
        return transferService.refreshQuote(id);
    }

    @PostMapping("/transfers/{id}/pay")
    public StartPaymentResponse startPayment(@PathVariable String id) throws StripeException {
        return transferService.startPayment(id);
    }

    @PostMapping("/transfers/{id}/pay-upi")
    public PublicTransferResponse payWithUpi(
            @PathVariable String id,
            @Valid @RequestBody UpiPaymentRequest request
    ) {
        return transferService.payWithUpi(id, request.upiPin());
    }

    @PostMapping("/transfers/{id}/verify")
    public PublicTransferResponse verifyTransfer(@PathVariable String id) throws StripeException {
        return transferService.verifyWithStripe(id);
    }

    @PostMapping("/transfers/{id}/cancel")
    public PublicTransferResponse cancelTransfer(@PathVariable String id) {
        return transferService.cancelTransfer(id);
    }
}
