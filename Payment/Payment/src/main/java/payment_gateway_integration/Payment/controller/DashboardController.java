package payment_gateway_integration.Payment.controller;

import com.stripe.exception.StripeException;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import payment_gateway_integration.Payment.dto.request.RefundRequest;
import payment_gateway_integration.Payment.dto.response.DashboardResponse;
import payment_gateway_integration.Payment.dto.response.TransferDetailsResponse;
import payment_gateway_integration.Payment.service.RefundService;
import payment_gateway_integration.Payment.service.TransferService;

import java.time.Instant;
import java.util.Map;

/**
 * Operations & Ledger endpoints for KPIs, inspecting transfers, multi-currency ledger entries,
 * optimistic-locked refunds, and Stripe reconciliation.
 */
@RestController
@RequestMapping("/api")
public class DashboardController {

    private final TransferService transferService;
    private final RefundService refundService;
    private final boolean stripeConfigured;
    private final boolean webhookConfigured;

    public DashboardController(
            TransferService transferService,
            RefundService refundService,
            @Value("${stripe.secret.key:}") String stripeSecretKey,
            @Value("${stripe.webhook.secret:}") String stripeWebhookSecret
    ) {
        this.transferService = transferService;
        this.refundService = refundService;
        this.stripeConfigured = stripeSecretKey != null && !stripeSecretKey.isBlank();
        this.webhookConfigured = stripeWebhookSecret != null && !stripeWebhookSecret.isBlank();
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of(
                "status", "UP",
                "service", "wiseflow-gateway",
                "stripeConfigured", stripeConfigured,
                "webhookConfigured", webhookConfigured,
                "timestamp", Instant.now().toString()
        );
    }

    @GetMapping("/dashboard")
    public DashboardResponse dashboard() {
        return transferService.getDashboard();
    }

    @GetMapping("/dashboard/transfers/{id}")
    public TransferDetailsResponse transferDetails(@PathVariable String id) {
        return transferService.getTransferDetails(id);
    }

    @PostMapping("/dashboard/transfers/{id}/refund")
    public TransferDetailsResponse refundTransfer(
            @PathVariable String id,
            @Valid @RequestBody RefundRequest request
    ) throws StripeException {
        return refundService.refundTransfer(id, request);
    }

    @PostMapping("/dashboard/transfers/{id}/sync")
    public TransferDetailsResponse syncTransfer(@PathVariable String id) throws StripeException {
        transferService.verifyWithStripe(id);
        return transferService.getTransferDetails(id);
    }
}
