package payment_gateway_integration.Payment.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import payment_gateway_integration.Payment.dto.request.CreateUserProfileRequest;
import payment_gateway_integration.Payment.dto.response.UserProfileResponse;
import payment_gateway_integration.Payment.model.UserProfile;
import payment_gateway_integration.Payment.repository.UserProfileRepository;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserProfileServiceTest {

    @Mock
    private UserProfileRepository userRepository;

    private UserProfileService userProfileService;

    @BeforeEach
    void setUp() {
        userProfileService = new UserProfileService(userRepository, new FxQuoteService());
    }

    @Test
    void registersIndianProfileWithMaskedKycMaskedBankUpiAndHashedPin() {
        CreateUserProfileRequest request = new CreateUserProfileRequest(
                "Arjun Mehta",
                "arjun@example.com",
                "9876543210",
                "IN",
                "PAN",
                "ABCDE1234F",
                "HDFC Bank",
                "501009912345",
                "HDFC0001234",
                "arjun@upipay",
                "4321"
        );

        when(userRepository.findByEmailIgnoreCase("arjun@example.com")).thenReturn(Optional.empty());
        when(userRepository.findByUpiIdIgnoreCase("arjun@upipay")).thenReturn(Optional.empty());
        when(userRepository.save(any(UserProfile.class))).thenAnswer(inv -> {
            UserProfile saved = inv.getArgument(0);
            // PIN must be hashed, never saved as raw 4 digits
            assertNotEquals("4321", saved.getUpiPinHash());
            userProfileService.verifyUpiPin(saved, "4321");
            assertThrows(IllegalArgumentException.class, () -> userProfileService.verifyUpiPin(saved, "9999"));
            return saved;
        });

        UserProfileResponse response = userProfileService.registerOrUpdateProfile(request);
        assertEquals("India", response.residencyCountry());
        assertEquals("inr", response.homeCurrency());
        assertEquals("*******34F", response.kycIdMasked());
        assertEquals("****2345", response.accountNumberMasked());
        assertEquals("arjun@upipay", response.upiId());
        assertTrue(response.hasUpiEnabled());
    }

    @Test
    void allowsSingaporeUpiAndBlocksUpiOutsideIndiaAndSingapore() {
        when(userRepository.findByEmailIgnoreCase(any())).thenReturn(Optional.empty());
        when(userRepository.save(any(UserProfile.class))).thenAnswer(inv -> inv.getArgument(0));

        // Singapore supports UPI/PayNow
        CreateUserProfileRequest sgReq = new CreateUserProfileRequest(
                "Mei Tan", "mei@sg.test", "81234567", "SG",
                "NRIC", "S9012345A", "DBS Bank", "0019283746", "DBSSSGSG",
                "mei@upisg", "1234"
        );
        when(userRepository.findByUpiIdIgnoreCase("mei@upisg")).thenReturn(Optional.empty());
        UserProfileResponse sg = userProfileService.registerOrUpdateProfile(sgReq);
        assertTrue(sg.hasUpiEnabled());
        assertEquals("mei@upisg", sg.upiId());

        // United States user supplying custom UPI ID is blocked with clear explanation
        CreateUserProfileRequest usBad = new CreateUserProfileRequest(
                "Liam Carter", "liam@us.test", "4155550100", "US",
                "SSN", "123456789", "Chase", "99887766", "CHASUS33",
                "liam@upi", "1234"
        );
        assertThrows(IllegalArgumentException.class, () -> userProfileService.registerOrUpdateProfile(usBad));

        // United States user with blank UPI registers cleanly with bank account only
        CreateUserProfileRequest usGood = new CreateUserProfileRequest(
                "Liam Carter", "liam@us.test", "4155550100", "US",
                "SSN", "123456789", "Chase", "99887766", "CHASUS33",
                "", ""
        );
        UserProfileResponse us = userProfileService.registerOrUpdateProfile(usGood);
        assertFalse(us.hasUpiEnabled());
        assertNull(us.upiId());
        assertEquals("usd", us.homeCurrency());
    }
}
