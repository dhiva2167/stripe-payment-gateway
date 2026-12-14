package payment_gateway_integration.Payment.model;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Immutable append-only audit ledger entry.
 * Each entry explicitly stores its own currency so USD charges, fees,
 * INR conversions, and refunds never mix currencies in one number.
 */
@Document(collection = "ledger_entries")
public class LedgerEntry {

    @Id
    private String id;

    @Indexed
    private String transferId;
    private LedgerEntryType type;
    private long signedAmountMinor;
    private String currency;
    private String stripeReference;
    private String note;
    private Instant createdAt;

    public LedgerEntry() {}

    public LedgerEntry(
            String transferId,
            LedgerEntryType type,
            long signedAmountMinor,
            String currency,
            String stripeReference,
            String note
    ) {
        this.transferId = transferId;
        this.type = type;
        this.signedAmountMinor = signedAmountMinor;
        this.currency = currency;
        this.stripeReference = stripeReference;
        this.note = note;
        this.createdAt = Instant.now();
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getTransferId() {
        return transferId;
    }

    public void setTransferId(String transferId) {
        this.transferId = transferId;
    }

    public LedgerEntryType getType() {
        return type;
    }

    public void setType(LedgerEntryType type) {
        this.type = type;
    }

    public long getSignedAmountMinor() {
        return signedAmountMinor;
    }

    public void setSignedAmountMinor(long signedAmountMinor) {
        this.signedAmountMinor = signedAmountMinor;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public String getStripeReference() {
        return stripeReference;
    }

    public void setStripeReference(String stripeReference) {
        this.stripeReference = stripeReference;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
