package payment_gateway_integration.Payment.repository;

import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;
import payment_gateway_integration.Payment.model.WebhookEventLog;

public interface WebhookEventRepository extends MongoRepository<WebhookEventLog, String> {

    boolean existsByStripeEventId(String stripeEventId);

    List<WebhookEventLog> findTop30ByOrderByReceivedAtDesc();
}
