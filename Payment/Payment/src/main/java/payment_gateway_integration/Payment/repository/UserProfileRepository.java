package payment_gateway_integration.Payment.repository;

import org.springframework.data.mongodb.repository.MongoRepository;
import payment_gateway_integration.Payment.model.UserProfile;

import java.util.List;
import java.util.Optional;

public interface UserProfileRepository extends MongoRepository<UserProfile, String> {

    Optional<UserProfile> findByEmailIgnoreCase(String email);

    Optional<UserProfile> findByUpiIdIgnoreCase(String upiId);

    Optional<UserProfile> findByMobileNumber(String mobileNumber);

    List<UserProfile> findAllByOrderByCreatedAtDesc();
}
