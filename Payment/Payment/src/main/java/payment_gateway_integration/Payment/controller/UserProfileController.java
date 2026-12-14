package payment_gateway_integration.Payment.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import payment_gateway_integration.Payment.dto.request.CreateUserProfileRequest;
import payment_gateway_integration.Payment.dto.response.UserProfileResponse;
import payment_gateway_integration.Payment.service.UserProfileService;

import java.util.List;

/**
 * Handles customer account creation, KYC/bank onboarding, profile loading, and UPI directory lookup.
 */
@RestController
@RequestMapping("/api/users")
public class UserProfileController {

    private final UserProfileService userProfileService;

    public UserProfileController(UserProfileService userProfileService) {
        this.userProfileService = userProfileService;
    }

    @PostMapping
    public ResponseEntity<UserProfileResponse> saveProfile(@Valid @RequestBody CreateUserProfileRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(userProfileService.registerOrUpdateProfile(request));
    }

    @GetMapping
    public List<UserProfileResponse> listProfiles() {
        return userProfileService.listProfiles();
    }

    @GetMapping("/{id}")
    public UserProfileResponse getProfile(@PathVariable String id) {
        return userProfileService.getProfile(id);
    }

    @GetMapping("/lookup")
    public UserProfileResponse lookupRecipient(@RequestParam String query) {
        return userProfileService.lookupDirectory(query);
    }

    @PostMapping("/demo")
    public List<UserProfileResponse> loadDemoProfiles() {
        return userProfileService.loadDemoProfiles();
    }
}
