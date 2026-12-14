package payment_gateway_integration.Payment.dto.response;

import payment_gateway_integration.Payment.model.UserProfile;

import java.time.Instant;

/**
 * Public-safe user profile returned to the frontend (excludes secret PIN hash).
 */
public record UserProfileResponse(
        String id,
        String fullName,
        String email,
        String mobileNumber,
        String residencyCountry,
        String countryCode,
        String homeCurrency,
        String kycIdType,
        String kycIdMasked,
        String bankName,
        String accountHolderName,
        String accountNumberMasked,
        String bankRoutingCode,
        String upiId,
        boolean hasUpiEnabled,
        Instant createdAt,
        Instant updatedAt
) {
    public static UserProfileResponse from(UserProfile user) {
        return new UserProfileResponse(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getMobileNumber(),
                user.getResidencyCountry(),
                user.getCountryCode(),
                user.getHomeCurrency(),
                user.getKycIdType(),
                user.getKycIdMasked(),
                user.getBankName(),
                user.getAccountHolderName(),
                user.getAccountNumberMasked(),
                user.getBankRoutingCode(),
                user.getUpiId(),
                user.isHasUpiEnabled(),
                user.getCreatedAt(),
                user.getUpdatedAt()
        );
    }
}
