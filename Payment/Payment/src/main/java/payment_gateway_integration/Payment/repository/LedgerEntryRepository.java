package payment_gateway_integration.Payment.repository;

import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;
import payment_gateway_integration.Payment.model.LedgerEntry;
import payment_gateway_integration.Payment.model.LedgerEntryType;

public interface LedgerEntryRepository extends MongoRepository<LedgerEntry, String> {

    List<LedgerEntry> findByTransferIdOrderByCreatedAtAsc(String transferId);

    boolean existsByTransferIdAndTypeAndStripeReference(
            String transferId, LedgerEntryType type, String stripeReference);
}
