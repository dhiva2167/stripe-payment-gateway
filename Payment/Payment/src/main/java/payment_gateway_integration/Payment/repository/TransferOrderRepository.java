package payment_gateway_integration.Payment.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;
import payment_gateway_integration.Payment.model.TransferOrder;

public interface TransferOrderRepository extends MongoRepository<TransferOrder, String> {

    Optional<TransferOrder> findByStripePaymentIntentId(String stripePaymentIntentId);

    List<TransferOrder> findAllByOrderByCreatedAtDesc();
}
