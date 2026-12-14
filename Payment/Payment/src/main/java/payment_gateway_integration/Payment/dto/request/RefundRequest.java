package payment_gateway_integration.Payment.dto.request;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Operator request to refund part or all of a collected transfer in minor units of sourceCurrency.
 */
public record RefundRequest(
        @NotNull(message = "Refund amount is required")
        @Min(value = 1, message = "Refund amount must be at least 1 minor unit")
        Long amountMinor,

        @Size(max = 200, message = "Reason cannot exceed 200 characters")
        String reason
) {
}
