package payment_gateway_integration.Payment.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * All onboarding details collected from a user before sending or receiving money:
 * residency, personal contact, KYC ID, bank account, and optional UPI ID + PIN.
 */
public record CreateUserProfileRequest(
        @NotBlank(message = "Full name is required")
        @Size(max = 80, message = "Full name cannot exceed 80 characters")
        String fullName,

        @NotBlank(message = "Email address is required")
        @Email(message = "Enter a valid email address")
        String email,

        @NotBlank(message = "Mobile number is required")
        @Size(min = 7, max = 20, message = "Mobile number must be between 7 and 20 characters")
        String mobileNumber,

        @NotBlank(message = "Residency country code is required")
        String countryCode,

        @NotBlank(message = "KYC document type is required (e.g. PAN, Passport, SSN)")
        @Size(max = 30)
        String kycIdType,

        @NotBlank(message = "KYC document number is required")
        @Size(min = 4, max = 32, message = "KYC ID must be at least 4 characters")
        String kycIdNumber,

        @NotBlank(message = "Bank name is required")
        @Size(max = 80)
        String bankName,

        @NotBlank(message = "Bank account / IBAN number is required")
        @Size(min = 4, max = 40, message = "Account number must be at least 4 characters")
        String accountNumber,

        @NotBlank(message = "IFSC / SWIFT / Routing code is required")
        @Size(min = 4, max = 20, message = "Bank code must be between 4 and 20 characters")
        String bankRoutingCode,

        @Size(max = 60)
        String upiId,

        String upiPin
) {
}
