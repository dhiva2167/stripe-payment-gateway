package payment_gateway_integration.Payment.service;

import org.springframework.stereotype.Service;
import payment_gateway_integration.Payment.dto.request.CreateUserProfileRequest;
import payment_gateway_integration.Payment.dto.response.CorridorResponse.CountryCurrency;
import payment_gateway_integration.Payment.dto.response.UserProfileResponse;
import payment_gateway_integration.Payment.exception.ConflictException;
import payment_gateway_integration.Payment.exception.ResourceNotFoundException;
import payment_gateway_integration.Payment.model.UserProfile;
import payment_gateway_integration.Payment.repository.UserProfileRepository;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Manages gateway user registration, residency KYC, linked bank accounts, and UPI handles/PINs.
 * Written cleanly in plain step-by-step logic so a junior developer can easily read and explain it.
 */
@Service
public class UserProfileService {

    private final UserProfileRepository userRepository;
    private final FxQuoteService fxQuoteService;

    public UserProfileService(UserProfileRepository userRepository, FxQuoteService fxQuoteService) {
        this.userRepository = userRepository;
        this.fxQuoteService = fxQuoteService;
    }

    public UserProfileResponse registerOrUpdateProfile(CreateUserProfileRequest req) {
        CountryCurrency country = fxQuoteService.findCountry(req.countryCode());
        boolean supportsUpi = fxQuoteService.supportsUpiCountry(country.countryCode());
        String cleanEmail = req.email().trim().toLowerCase(Locale.ROOT);
        Instant now = Instant.now();

        UserProfile user = userRepository.findByEmailIgnoreCase(cleanEmail).orElse(null);
        boolean isNewUser = (user == null);
        if (isNewUser) {
            user = new UserProfile();
            user.setId("usr_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10));
            user.setCreatedAt(now);
        }

        user.setFullName(req.fullName().trim());
        user.setEmail(cleanEmail);
        user.setMobileNumber(req.mobileNumber().trim());
        user.setResidencyCountry(country.countryName());
        user.setCountryCode(country.countryCode());
        user.setHomeCurrency(country.currency());

        // Mask sensitive KYC and bank numbers before persisting in MongoDB
        user.setKycIdType(req.kycIdType().trim().toUpperCase(Locale.ROOT));
        user.setKycIdMasked(maskTail(req.kycIdNumber(), 3));
        user.setBankName(req.bankName().trim());
        user.setAccountHolderName(req.fullName().trim());
        user.setAccountNumberMasked(fxQuoteService.maskAccountReference(req.accountNumber()));
        user.setBankRoutingCode(req.bankRoutingCode().trim().toUpperCase(Locale.ROOT));

        // Enforce UPI eligibility rule: UPI works ONLY for India ("IN") and Singapore ("SG")
        if (supportsUpi) {
            String normalizedUpi = buildOrValidateUpiId(req.upiId(), cleanEmail, country.countryCode());
            ensureUpiAvailableForUser(normalizedUpi, user.getId());
            user.setUpiId(normalizedUpi);
            user.setHasUpiEnabled(true);

            if (req.upiPin() != null && !req.upiPin().isBlank()) {
                user.setUpiPinHash(hashPin(validateFourDigitPin(req.upiPin())));
            } else if (user.getUpiPinHash() == null) {
                throw new IllegalArgumentException("Set a 4-digit UPI PIN for India/Singapore UPI payments");
            }
        } else {
            if (req.upiId() != null && !req.upiId().isBlank()) {
                throw new IllegalArgumentException(
                        "UPI handles work only for India and Singapore residents. Leave UPI blank for "
                                + country.countryName() + "."
                );
            }
            user.setUpiId(null);
            user.setUpiPinHash(null);
            user.setHasUpiEnabled(false);
        }

        user.setUpdatedAt(now);
        return UserProfileResponse.from(userRepository.save(user));
    }

    public UserProfileResponse getProfile(String userId) {
        return UserProfileResponse.from(findByIdOrThrow(userId));
    }

    public List<UserProfileResponse> listProfiles() {
        return userRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(UserProfileResponse::from)
                .toList();
    }

    public UserProfileResponse lookupDirectory(String query) {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("Enter a UPI ID, email, or mobile number to look up");
        }
        String clean = query.trim();
        UserProfile found = userRepository.findByUpiIdIgnoreCase(clean)
                .or(() -> userRepository.findByEmailIgnoreCase(clean))
                .or(() -> userRepository.findByMobileNumber(clean))
                .orElseThrow(() -> new ResourceNotFoundException("No registered user matches: " + clean));
        return UserProfileResponse.from(found);
    }

    /** Creates ready-to-test demo accounts across India, Singapore, and the US (default UPI PIN: 1234). */
    public List<UserProfileResponse> loadDemoProfiles() {
        registerOrUpdateProfile(new CreateUserProfileRequest(
                "Arjun Mehta", "arjun@demo.in", "9876543210", "IN",
                "PAN", "ABCDE1234F", "HDFC Bank", "501009912345", "HDFC0001234",
                "arjun@upipay", "1234"
        ));
        registerOrUpdateProfile(new CreateUserProfileRequest(
                "Priya Nair", "priya@demo.in", "9876501234", "IN",
                "PAN", "PQRST5678L", "State Bank of India", "302008819988", "SBIN0004321",
                "priya@upipay", "1234"
        ));
        registerOrUpdateProfile(new CreateUserProfileRequest(
                "Mei Tan", "mei@demo.sg", "81234567", "SG",
                "NRIC", "S9012345A", "DBS Bank", "0019283746", "DBSSSGSG",
                "mei@upisg", "1234"
        ));
        registerOrUpdateProfile(new CreateUserProfileRequest(
                "Liam Carter", "liam@demo.us", "4155550199", "US",
                "SSN_LAST4", "77889900", "JPMorgan Chase", "449900118877", "CHASUS33",
                "", ""
        ));
        return listProfiles();
    }

    public UserProfile findByIdOrThrow(String userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User profile not found: " + userId));
    }

    public void verifyUpiPin(UserProfile user, String rawPin) {
        if (!user.isHasUpiEnabled() || user.getUpiPinHash() == null) {
            throw new IllegalArgumentException("This account does not have UPI enabled");
        }
        String validated = validateFourDigitPin(rawPin);
        if (!hashPin(validated).equals(user.getUpiPinHash())) {
            throw new IllegalArgumentException("Incorrect 4-digit UPI PIN");
        }
    }

    private String buildOrValidateUpiId(String rawUpi, String email, String countryCode) {
        String handle;
        if (rawUpi != null && !rawUpi.isBlank()) {
            handle = rawUpi.trim().toLowerCase(Locale.ROOT);
        } else {
            String prefix = email.split("@")[0].replaceAll("[^a-z0-9._-]", "");
            String suffix = "SG".equalsIgnoreCase(countryCode) ? "@upisg" : "@upipay";
            handle = prefix + suffix;
        }
        if (!handle.contains("@") || handle.contains(" ") || handle.length() < 5) {
            throw new IllegalArgumentException("UPI ID must look like name@upipay (no spaces)");
        }
        return handle;
    }

    private void ensureUpiAvailableForUser(String upiId, String currentUserId) {
        userRepository.findByUpiIdIgnoreCase(upiId).ifPresent(other -> {
            if (!other.getId().equals(currentUserId)) {
                throw new ConflictException("UPI ID is already registered to another user: " + upiId);
            }
        });
    }

    private String validateFourDigitPin(String pin) {
        String clean = pin == null ? "" : pin.trim();
        if (!clean.matches("\\d{4}")) {
            throw new IllegalArgumentException("UPI PIN must be exactly 4 digits");
        }
        return clean;
    }

    private String maskTail(String value, int visibleCount) {
        String trimmed = value.trim();
        if (trimmed.length() <= visibleCount) {
            return "****";
        }
        int maskedLen = trimmed.length() - visibleCount;
        return "*".repeat(maskedLen) + trimmed.substring(trimmed.length() - visibleCount);
    }

    private String hashPin(String pin) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(("wiseflow-upi:" + pin).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
