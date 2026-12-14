package payment_gateway_integration.Payment.dto.response;

import payment_gateway_integration.Payment.model.TransferOrder;
import payment_gateway_integration.Payment.model.WebhookEventLog;

import java.util.List;
import java.util.Map;

/**
 * Operations dashboard overview: multi-currency volume KPIs, transfers, and webhook verification logs.
 */
public record DashboardResponse(
        long totalTransfers,
        long awaitingCount,
        long completedCount,
        long refundedCount,
        Map<String, Long> volumeSentByCurrency,
        Map<String, Long> refundedByCurrency,
        List<TransferOrder> transfers,
        List<WebhookEventLog> webhookLogs
) {
}
