package payment_gateway_integration.Payment.model;

import java.math.BigDecimal;
import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Core international transfer document stored in MongoDB.
 * Holds both the locked FX quote (valid for 15 minutes) and Stripe payment state.
 * @Version enables optimistic locking so concurrent refund requests cannot over-refund.
 */
@Document(collection = "transfers")
public class TransferOrder {

    @Id
    private String id;

    // Sender profile & corridor classification
    private String senderUserId;
    private String senderName;
    private String senderCountry;
    private String senderUpiId;
    private CorridorType corridorType;
    private String paymentMethod; // "UPI" or "STRIPE_CARD"

    // Recipient details (bank reference is always masked before saving)
    private String recipientName;
    private String recipientCountry;
    private String recipientDeliveryRail; // "UPI" or "BANK_ACCOUNT"
    private String recipientBankName;
    private String recipientBankRefMasked;
    private String recipientRoutingCode;
    private String recipientUpiId;
    private String purpose;

    // Step 1: Locked FX quote amounts
    private String sourceCurrency;
    private String targetCurrency;
    private long sendAmountMinor;
    private long feeMinor;
    private long convertedSourceMinor;
    private long receiveAmountMinor;
    private BigDecimal fxRate;
    private Instant quoteExpiresAt;

    // Settlement & refund tracking (in sourceCurrency minor units)
    private long refundedSourceMinor;
    private TransferStatus status;

    @Indexed(unique = true, sparse = true)
    private String stripePaymentIntentId;
    private String clientSecret;
    private String upiTransactionRef;
    private String lastError;

    @Version
    private Long version;

    private Instant createdAt;
    private Instant updatedAt;

    public long remainingRefundableMinor() {
        return Math.max(0L, sendAmountMinor - refundedSourceMinor);
    }

    public boolean isQuoteExpiredAt(Instant now) {
        return quoteExpiresAt != null && now.isAfter(quoteExpiresAt);
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getSenderUserId() {
        return senderUserId;
    }

    public void setSenderUserId(String senderUserId) {
        this.senderUserId = senderUserId;
    }

    public String getSenderName() {
        return senderName;
    }

    public void setSenderName(String senderName) {
        this.senderName = senderName;
    }

    public String getSenderCountry() {
        return senderCountry;
    }

    public void setSenderCountry(String senderCountry) {
        this.senderCountry = senderCountry;
    }

    public String getSenderUpiId() {
        return senderUpiId;
    }

    public void setSenderUpiId(String senderUpiId) {
        this.senderUpiId = senderUpiId;
    }

    public CorridorType getCorridorType() {
        return corridorType;
    }

    public void setCorridorType(CorridorType corridorType) {
        this.corridorType = corridorType;
    }

    public String getPaymentMethod() {
        return paymentMethod;
    }

    public void setPaymentMethod(String paymentMethod) {
        this.paymentMethod = paymentMethod;
    }

    public String getRecipientName() {
        return recipientName;
    }

    public void setRecipientName(String recipientName) {
        this.recipientName = recipientName;
    }

    public String getRecipientCountry() {
        return recipientCountry;
    }

    public void setRecipientCountry(String recipientCountry) {
        this.recipientCountry = recipientCountry;
    }

    public String getRecipientDeliveryRail() {
        return recipientDeliveryRail;
    }

    public void setRecipientDeliveryRail(String recipientDeliveryRail) {
        this.recipientDeliveryRail = recipientDeliveryRail;
    }

    public String getRecipientBankName() {
        return recipientBankName;
    }

    public void setRecipientBankName(String recipientBankName) {
        this.recipientBankName = recipientBankName;
    }

    public String getRecipientBankRefMasked() {
        return recipientBankRefMasked;
    }

    public void setRecipientBankRefMasked(String recipientBankRefMasked) {
        this.recipientBankRefMasked = recipientBankRefMasked;
    }

    public String getRecipientRoutingCode() {
        return recipientRoutingCode;
    }

    public void setRecipientRoutingCode(String recipientRoutingCode) {
        this.recipientRoutingCode = recipientRoutingCode;
    }

    public String getRecipientUpiId() {
        return recipientUpiId;
    }

    public void setRecipientUpiId(String recipientUpiId) {
        this.recipientUpiId = recipientUpiId;
    }

    public String getPurpose() {
        return purpose;
    }

    public void setPurpose(String purpose) {
        this.purpose = purpose;
    }

    public String getSourceCurrency() {
        return sourceCurrency;
    }

    public void setSourceCurrency(String sourceCurrency) {
        this.sourceCurrency = sourceCurrency;
    }

    public String getTargetCurrency() {
        return targetCurrency;
    }

    public void setTargetCurrency(String targetCurrency) {
        this.targetCurrency = targetCurrency;
    }

    public long getSendAmountMinor() {
        return sendAmountMinor;
    }

    public void setSendAmountMinor(long sendAmountMinor) {
        this.sendAmountMinor = sendAmountMinor;
    }

    public long getFeeMinor() {
        return feeMinor;
    }

    public void setFeeMinor(long feeMinor) {
        this.feeMinor = feeMinor;
    }

    public long getConvertedSourceMinor() {
        return convertedSourceMinor;
    }

    public void setConvertedSourceMinor(long convertedSourceMinor) {
        this.convertedSourceMinor = convertedSourceMinor;
    }

    public long getReceiveAmountMinor() {
        return receiveAmountMinor;
    }

    public void setReceiveAmountMinor(long receiveAmountMinor) {
        this.receiveAmountMinor = receiveAmountMinor;
    }

    public BigDecimal getFxRate() {
        return fxRate;
    }

    public void setFxRate(BigDecimal fxRate) {
        this.fxRate = fxRate;
    }

    public Instant getQuoteExpiresAt() {
        return quoteExpiresAt;
    }

    public void setQuoteExpiresAt(Instant quoteExpiresAt) {
        this.quoteExpiresAt = quoteExpiresAt;
    }

    public long getRefundedSourceMinor() {
        return refundedSourceMinor;
    }

    public void setRefundedSourceMinor(long refundedSourceMinor) {
        this.refundedSourceMinor = refundedSourceMinor;
    }

    public TransferStatus getStatus() {
        return status;
    }

    public void setStatus(TransferStatus status) {
        this.status = status;
    }

    public String getStripePaymentIntentId() {
        return stripePaymentIntentId;
    }

    public void setStripePaymentIntentId(String stripePaymentIntentId) {
        this.stripePaymentIntentId = stripePaymentIntentId;
    }

    public String getClientSecret() {
        return clientSecret;
    }

    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    public String getUpiTransactionRef() {
        return upiTransactionRef;
    }

    public void setUpiTransactionRef(String upiTransactionRef) {
        this.upiTransactionRef = upiTransactionRef;
    }

    public String getLastError() {
        return lastError;
    }

    public void setLastError(String lastError) {
        this.lastError = lastError;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
