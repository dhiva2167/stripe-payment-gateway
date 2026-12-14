package payment_gateway_integration.Payment.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Stores a customer's gateway profile created before any money transfer:
 * personal residency, masked KYC ID, linked bank account, and optional UPI ID (India & Singapore only).
 */
@Document(collection = "user_profiles")
public class UserProfile {

    @Id
    private String id;

    // Personal and residency information
    private String fullName;

    @Indexed(unique = true)
    private String email;
    private String mobileNumber;
    private String residencyCountry;
    private String countryCode;
    private String homeCurrency;

    // KYC verification details (stored masked)
    private String kycIdType;
    private String kycIdMasked;

    // Linked bank account details (account number stored masked)
    private String bankName;
    private String accountHolderName;
    private String accountNumberMasked;
    private String bankRoutingCode;

    // UPI details (enabled only for India "IN" and Singapore "SG")
    @Indexed(unique = true, sparse = true)
    private String upiId;
    private String upiPinHash;
    private boolean hasUpiEnabled;

    private Instant createdAt;
    private Instant updatedAt;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getMobileNumber() {
        return mobileNumber;
    }

    public void setMobileNumber(String mobileNumber) {
        this.mobileNumber = mobileNumber;
    }

    public String getResidencyCountry() {
        return residencyCountry;
    }

    public void setResidencyCountry(String residencyCountry) {
        this.residencyCountry = residencyCountry;
    }

    public String getCountryCode() {
        return countryCode;
    }

    public void setCountryCode(String countryCode) {
        this.countryCode = countryCode;
    }

    public String getHomeCurrency() {
        return homeCurrency;
    }

    public void setHomeCurrency(String homeCurrency) {
        this.homeCurrency = homeCurrency;
    }

    public String getKycIdType() {
        return kycIdType;
    }

    public void setKycIdType(String kycIdType) {
        this.kycIdType = kycIdType;
    }

    public String getKycIdMasked() {
        return kycIdMasked;
    }

    public void setKycIdMasked(String kycIdMasked) {
        this.kycIdMasked = kycIdMasked;
    }

    public String getBankName() {
        return bankName;
    }

    public void setBankName(String bankName) {
        this.bankName = bankName;
    }

    public String getAccountHolderName() {
        return accountHolderName;
    }

    public void setAccountHolderName(String accountHolderName) {
        this.accountHolderName = accountHolderName;
    }

    public String getAccountNumberMasked() {
        return accountNumberMasked;
    }

    public void setAccountNumberMasked(String accountNumberMasked) {
        this.accountNumberMasked = accountNumberMasked;
    }

    public String getBankRoutingCode() {
        return bankRoutingCode;
    }

    public void setBankRoutingCode(String bankRoutingCode) {
        this.bankRoutingCode = bankRoutingCode;
    }

    public String getUpiId() {
        return upiId;
    }

    public void setUpiId(String upiId) {
        this.upiId = upiId;
    }

    public String getUpiPinHash() {
        return upiPinHash;
    }

    public void setUpiPinHash(String upiPinHash) {
        this.upiPinHash = upiPinHash;
    }

    public boolean isHasUpiEnabled() {
        return hasUpiEnabled;
    }

    public void setHasUpiEnabled(boolean hasUpiEnabled) {
        this.hasUpiEnabled = hasUpiEnabled;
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
