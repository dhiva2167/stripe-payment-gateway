package payment_gateway_integration.Payment.dto.request;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import payment_gateway_integration.Payment.model.CorridorType;

import java.math.BigDecimal;

/**
 * Request body to create a transfer after selecting user profile, corridor, receiver details, and amount.
 */
public record CreateTransferRequest(
        String senderUserId,

        @NotBlank(message = "Sender name is required")
        @Size(max = 80, message = "Sender name cannot exceed 80 characters")
        String senderName,

        @NotBlank(message = "Sender residency country is required")
        @Size(max = 60, message = "Sender country cannot exceed 60 characters")
        String senderCountry,

        CorridorType corridorType,

        @NotBlank(message = "Recipient name is required")
        @Size(max = 80, message = "Recipient name cannot exceed 80 characters")
        String recipientName,

        @NotBlank(message = "Recipient country is required")
        @Size(max = 60, message = "Recipient country cannot exceed 60 characters")
        String recipientCountry,

        String recipientDeliveryRail, // "UPI" or "BANK_ACCOUNT"

        @Size(max = 80)
        String recipientBankName,

        @Size(max = 64)
        String recipientBankRef,

        @Size(max = 20)
        String recipientRoutingCode,

        @Size(max = 60)
        String recipientUpiId,

        @NotBlank(message = "Transfer purpose is required")
        @Size(max = 120, message = "Purpose cannot exceed 120 characters")
        String purpose,

        @NotBlank(message = "Source currency is required")
        String sourceCurrency,

        @NotBlank(message = "Target currency is required")
        String targetCurrency,

        BigDecimal sendAmount,

        BigDecimal receiveAmount
) {
    @AssertTrue(message = "Enter a positive sendAmount or receiveAmount")
    public boolean isAmountValid() {
        if (sendAmount != null && sendAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return false;
        }
        if (receiveAmount != null && receiveAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return false;
        }
        return sendAmount != null || receiveAmount != null;
    }
}
