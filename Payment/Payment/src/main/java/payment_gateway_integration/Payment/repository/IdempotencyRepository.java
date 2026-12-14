package payment_gateway_integration.Payment.repository;

import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;
import payment_gateway_integration.Payment.model.IdempotencyRecord;

public interface IdempotencyRepository extends MongoRepository<IdempotencyRecord, String> {

    Optional<IdempotencyRecord> findByIdempotencyKey(String idempotencyKey);
}
