package payment_gateway_integration.Payment.dto.request;

import jakarta.validation.constraints.NotBlank;

/** Request payload to authorize a transfer with the sender's 4-digit UPI PIN. */
public record UpiPaymentRequest(
        @NotBlank(message = "Enter your 4-digit UPI PIN")
        String upiPin
) {
}
