package payment_gateway_integration.Payment.service;

import com.stripe.exception.StripeException;
import com.stripe.model.PaymentIntent;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import payment_gateway_integration.Payment.client.StripeGatewayClient;
import payment_gateway_integration.Payment.dto.request.CreateTransferRequest;
import payment_gateway_integration.Payment.dto.response.CorridorResponse.CountryCurrency;
import payment_gateway_integration.Payment.dto.response.DashboardResponse;
import payment_gateway_integration.Payment.dto.response.FxQuoteResponse;
import payment_gateway_integration.Payment.dto.response.PublicTransferResponse;
import payment_gateway_integration.Payment.dto.response.StartPaymentResponse;
import payment_gateway_integration.Payment.dto.response.TransferDetailsResponse;
import payment_gateway_integration.Payment.exception.ConflictException;
import payment_gateway_integration.Payment.exception.ResourceNotFoundException;
import payment_gateway_integration.Payment.model.CorridorType;
import payment_gateway_integration.Payment.model.IdempotencyRecord;
import payment_gateway_integration.Payment.model.LedgerEntry;
import payment_gateway_integration.Payment.model.LedgerEntryType;
import payment_gateway_integration.Payment.model.TransferOrder;
import payment_gateway_integration.Payment.model.TransferStatus;
import payment_gateway_integration.Payment.model.UserProfile;
import payment_gateway_integration.Payment.model.WebhookEventLog;
import payment_gateway_integration.Payment.repository.IdempotencyRepository;
import payment_gateway_integration.Payment.repository.LedgerEntryRepository;
import payment_gateway_integration.Payment.repository.TransferOrderRepository;
import payment_gateway_integration.Payment.repository.WebhookEventRepository;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Handles international and UPI transfers in simple, beginner-readable steps:
 * 1. Validate corridor rules (India->India, India->International, International->India).
 * 2. Enforce that UPI works only in India & Singapore; international receivers require bank details.
 * 3. Support authorization by 4-digit UPI PIN OR Stripe card PaymentIntent.
 * 4. Record every debit, fee, FX conversion, and payout in the append-only ledger.
 */
@Service
public class TransferService {

    private static final Duration IDEMPOTENCY_TTL = Duration.ofHours(24);
    private static final Set<TransferStatus> SETTLED_OR_LATER = EnumSet.of(
            TransferStatus.FUNDS_COLLECTED,
            TransferStatus.PAYOUT_COMPLETED,
            TransferStatus.PARTIALLY_REFUNDED,
            TransferStatus.REFUNDED
    );

    private final TransferOrderRepository transferRepository;
    private final LedgerEntryRepository ledgerRepository;
    private final IdempotencyRepository idempotencyRepository;
    private final WebhookEventRepository webhookEventRepository;
    private final UserProfileService userProfileService;
    private final FxQuoteService fxQuoteService;
    private final StripeGatewayClient stripeClient;

    public TransferService(
            TransferOrderRepository transferRepository,
            LedgerEntryRepository ledgerRepository,
            IdempotencyRepository idempotencyRepository,
            WebhookEventRepository webhookEventRepository,
            UserProfileService userProfileService,
            FxQuoteService fxQuoteService,
            StripeGatewayClient stripeClient
    ) {
        this.transferRepository = transferRepository;
        this.ledgerRepository = ledgerRepository;
        this.idempotencyRepository = idempotencyRepository;
        this.webhookEventRepository = webhookEventRepository;
        this.userProfileService = userProfileService;
        this.fxQuoteService = fxQuoteService;
        this.stripeClient = stripeClient;
    }

    public PublicTransferResponse createTransfer(CreateTransferRequest request, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("Idempotency-Key header is required");
        }
        String trimmedKey = idempotencyKey.trim();

        // Step 1: Load registered sender profile if provided
        String senderUserId = null;
        String senderName = request.senderName().trim();
        String senderCountry = request.senderCountry().trim();
        String senderUpiId = null;
        if (request.senderUserId() != null && !request.senderUserId().isBlank()) {
            UserProfile sender = userProfileService.findByIdOrThrow(request.senderUserId().trim());
            senderUserId = sender.getId();
            senderName = sender.getFullName();
            senderCountry = sender.getResidencyCountry();
            senderUpiId = sender.getUpiId();
        }

        // Step 2: Calculate live quote (fee is 0 for INR->INR domestic UPI, 0.65% for cross-border)
        FxQuoteResponse quote = fxQuoteService.calculateQuote(
                request.sourceCurrency(),
                request.targetCurrency(),
                request.sendAmount(),
                request.receiveAmount()
        );

        // Step 3: Validate corridor and India/Singapore UPI vs Bank Account rules
        CorridorType corridor = resolveCorridor(request, quote.sourceCurrency(), quote.targetCurrency());
        CountryCurrency senderCountryInfo = fxQuoteService.findCountry(senderCountry);
        CountryCurrency recipientCountryInfo = fxQuoteService.findCountry(request.recipientCountry());
        String deliveryRail = normalizeDeliveryRail(
                request.recipientDeliveryRail(),
                corridor,
                recipientCountryInfo.countryCode()
        );
        validateCorridorRules(
                request,
                corridor,
                senderCountryInfo,
                recipientCountryInfo,
                deliveryRail,
                quote.sourceCurrency(),
                quote.targetCurrency()
        );

        String cleanRecipientUpi = cleanOrNull(request.recipientUpiId());
        String maskedAccount = (request.recipientBankRef() != null && !request.recipientBankRef().isBlank())
                ? fxQuoteService.maskAccountReference(request.recipientBankRef())
                : "UPI:" + cleanRecipientUpi;

        // Step 4: Check Idempotency-Key so retries never create duplicate transfers
        String requestHash = hashTransferRequest(request, quote.sourceCurrency(), quote.targetCurrency(), corridor, deliveryRail);
        IdempotencyRecord existingRecord = idempotencyRepository.findByIdempotencyKey(trimmedKey).orElse(null);
        if (existingRecord != null) {
            return resolveExistingIdempotentTransfer(existingRecord, requestHash);
        }

        // Step 5: Save locked transfer in MongoDB
        Instant now = Instant.now();
        TransferOrder order = new TransferOrder();
        order.setId("trf_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        order.setSenderUserId(senderUserId);
        order.setSenderName(senderName);
        order.setSenderCountry(senderCountryInfo.countryName());
        order.setSenderUpiId(senderUpiId);
        order.setCorridorType(corridor);
        order.setRecipientName(request.recipientName().trim());
        order.setRecipientCountry(recipientCountryInfo.countryName());
        order.setRecipientDeliveryRail(deliveryRail);
        order.setRecipientBankName(cleanOrNull(request.recipientBankName()));
        order.setRecipientBankRefMasked(maskedAccount);
        order.setRecipientRoutingCode(cleanUpperOrNull(request.recipientRoutingCode()));
        order.setRecipientUpiId(cleanRecipientUpi != null ? cleanRecipientUpi.toLowerCase(Locale.ROOT) : null);
        order.setPurpose(request.purpose().trim());
        order.setSourceCurrency(quote.sourceCurrency());
        order.setTargetCurrency(quote.targetCurrency());
        order.setSendAmountMinor(quote.sendAmountMinor());
        order.setFeeMinor(quote.feeMinor());
        order.setConvertedSourceMinor(quote.convertedSourceMinor());
        order.setReceiveAmountMinor(quote.receiveAmountMinor());
        order.setFxRate(quote.fxRate());
        order.setQuoteExpiresAt(quote.expiresAt());
        order.setRefundedSourceMinor(0L);
        order.setStatus(TransferStatus.AWAITING_PAYMENT);
        order.setCreatedAt(now);
        order.setUpdatedAt(now);

        TransferOrder saved = transferRepository.save(order);
        try {
            idempotencyRepository.save(new IdempotencyRecord(
                    trimmedKey,
                    requestHash,
                    saved.getId(),
                    now.plus(IDEMPOTENCY_TTL)
            ));
        } catch (DuplicateKeyException duplicateKey) {
            transferRepository.deleteById(saved.getId());
            IdempotencyRecord winner = idempotencyRepository.findByIdempotencyKey(trimmedKey)
                    .orElseThrow(() -> new ConflictException("Concurrent idempotency conflict; please retry"));
            return resolveExistingIdempotentTransfer(winner, requestHash);
        }

        ledgerRepository.save(new LedgerEntry(
                saved.getId(),
                LedgerEntryType.TRANSFER_CREATED,
                saved.getSendAmountMinor(),
                saved.getSourceCurrency(),
                null,
                "Transfer created (" + corridor + ") to " + saved.getRecipientName()
                        + " via " + saved.getRecipientDeliveryRail()
        ));

        return PublicTransferResponse.from(saved, false);
    }

    /** Authorizes a pending transfer using the sender's registered 4-digit UPI PIN (India / Singapore only). */
    public PublicTransferResponse payWithUpi(String transferId, String upiPin) {
        TransferOrder order = findTransferOrThrow(transferId);
        if (SETTLED_OR_LATER.contains(order.getStatus()) || order.getStatus() == TransferStatus.CANCELLED) {
            throw new ConflictException("Transfer is already closed (status: " + order.getStatus() + ")");
        }
        Instant now = Instant.now();
        if (order.isQuoteExpiredAt(now)) {
            order.setStatus(TransferStatus.EXPIRED);
            order.setUpdatedAt(now);
            transferRepository.save(order);
            throw new ConflictException("Your 15-minute FX quote has expired. Refresh the rate before paying.");
        }
        if (!fxQuoteService.supportsUpiCountry(order.getSenderCountry())) {
            throw new IllegalArgumentException(
                    "UPI works only for senders in India and Singapore. Please complete card payment via Stripe."
            );
        }
        if (order.getSenderUserId() == null || order.getSenderUserId().isBlank()) {
            throw new IllegalArgumentException("Link a registered UPI profile before paying with a UPI PIN.");
        }

        UserProfile sender = userProfileService.findByIdOrThrow(order.getSenderUserId());
        userProfileService.verifyUpiPin(sender, upiPin);

        String utr = "UTR" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
        order.setPaymentMethod("UPI");
        order.setUpiTransactionRef(utr);
        order = markCollectedAndDispatched(order, utr, "UPI authorization (" + sender.getUpiId() + ")");
        return PublicTransferResponse.from(order, false);
    }

    public PublicTransferResponse getPublicTransfer(String transferId) {
        TransferOrder order = findTransferOrThrow(transferId);
        Instant now = Instant.now();
        if (order.getStatus() == TransferStatus.AWAITING_PAYMENT && order.isQuoteExpiredAt(now)) {
            order.setStatus(TransferStatus.EXPIRED);
            order.setUpdatedAt(now);
            order = transferRepository.save(order);
        }
        return PublicTransferResponse.from(order, false);
    }

    public PublicTransferResponse refreshQuote(String transferId) {
        TransferOrder order = findTransferOrThrow(transferId);
        if (order.getStatus() != TransferStatus.AWAITING_PAYMENT
                && order.getStatus() != TransferStatus.EXPIRED) {
            throw new ConflictException(
                    "FX quote can only be refreshed before payment starts (current status: " + order.getStatus() + ")"
            );
        }

        FxQuoteResponse refreshed = fxQuoteService.quoteFromSendMinor(
                order.getSourceCurrency(),
                order.getTargetCurrency(),
                order.getSendAmountMinor()
        );
        order.setFeeMinor(refreshed.feeMinor());
        order.setConvertedSourceMinor(refreshed.convertedSourceMinor());
        order.setReceiveAmountMinor(refreshed.receiveAmountMinor());
        order.setFxRate(refreshed.fxRate());
        order.setQuoteExpiresAt(refreshed.expiresAt());
        order.setStatus(TransferStatus.AWAITING_PAYMENT);
        order.setStripePaymentIntentId(null);
        order.setClientSecret(null);
        order.setLastError(null);
        order.setUpdatedAt(Instant.now());

        TransferOrder saved = transferRepository.save(order);
        ledgerRepository.save(new LedgerEntry(
                saved.getId(),
                LedgerEntryType.QUOTE_REFRESHED,
                saved.getReceiveAmountMinor(),
                saved.getTargetCurrency(),
                null,
                "15-minute FX lock refreshed at rate " + saved.getFxRate().toPlainString()
        ));

        return PublicTransferResponse.from(saved, false);
    }

    /** Creates or resumes a Stripe PaymentIntent when paying by card (international or India->Intl card). */
    public StartPaymentResponse startPayment(String transferId) throws StripeException {
        TransferOrder order = findTransferOrThrow(transferId);
        if (SETTLED_OR_LATER.contains(order.getStatus()) || order.getStatus() == TransferStatus.CANCELLED) {
            throw new ConflictException("Transfer cannot be paid in status: " + order.getStatus());
        }

        Instant now = Instant.now();
        if (order.isQuoteExpiredAt(now)) {
            if (order.getStatus() == TransferStatus.AWAITING_PAYMENT) {
                order.setStatus(TransferStatus.EXPIRED);
                order.setUpdatedAt(now);
                transferRepository.save(order);
            }
            throw new ConflictException("Your 15-minute FX quote has expired. Refresh the rate before paying.");
        }

        if (order.getStripePaymentIntentId() != null && order.getClientSecret() != null) {
            return new StartPaymentResponse(
                    order.getId(),
                    order.getClientSecret(),
                    order.getSendAmountMinor(),
                    order.getSourceCurrency(),
                    order.getReceiveAmountMinor(),
                    order.getTargetCurrency(),
                    order.getRecipientName(),
                    order.getQuoteExpiresAt(),
                    true
            );
        }

        String stripeIdempotencyKey = "trf_pay_" + order.getId() + "_" + order.getQuoteExpiresAt().toEpochMilli();
        PaymentIntent intent = stripeClient.createPaymentIntent(
                order.getSendAmountMinor(),
                order.getSourceCurrency(),
                order.getId(),
                order.getPurpose(),
                stripeIdempotencyKey
        );

        order.setPaymentMethod("STRIPE_CARD");
        order.setStripePaymentIntentId(intent.getId());
        order.setClientSecret(intent.getClientSecret());
        order.setStatus(TransferStatus.PAYMENT_PROCESSING);
        order.setLastError(null);
        order.setUpdatedAt(now);
        TransferOrder saved = transferRepository.save(order);

        ledgerRepository.save(new LedgerEntry(
                saved.getId(),
                LedgerEntryType.PAYMENT_STARTED,
                saved.getSendAmountMinor(),
                saved.getSourceCurrency(),
                intent.getId(),
                "Stripe card collection initiated for " + saved.getPurpose()
        ));

        return new StartPaymentResponse(
                saved.getId(),
                saved.getClientSecret(),
                saved.getSendAmountMinor(),
                saved.getSourceCurrency(),
                saved.getReceiveAmountMinor(),
                saved.getTargetCurrency(),
                saved.getRecipientName(),
                saved.getQuoteExpiresAt(),
                false
        );
    }

    public PublicTransferResponse verifyWithStripe(String transferId) throws StripeException {
        TransferOrder order = findTransferOrThrow(transferId);
        if (order.getStripePaymentIntentId() == null) {
            return PublicTransferResponse.from(order, false);
        }

        PaymentIntent intent = stripeClient.retrievePaymentIntent(order.getStripePaymentIntentId());
        String stripeStatus = intent.getStatus();
        if ("succeeded".equalsIgnoreCase(stripeStatus)) {
            order = markCollectedAndDispatched(order, intent.getId(), "Verified directly with Stripe API");
        } else if ("canceled".equalsIgnoreCase(stripeStatus) && !SETTLED_OR_LATER.contains(order.getStatus())) {
            markPaymentFailed(order, intent.getId(), "Stripe PaymentIntent was canceled");
        } else if ("requires_payment_method".equalsIgnoreCase(stripeStatus)
                && intent.getLastPaymentError() != null
                && !SETTLED_OR_LATER.contains(order.getStatus())) {
            String msg = intent.getLastPaymentError().getMessage();
            markPaymentFailed(order, intent.getId(), msg != null ? msg : "Card authorization failed");
        }
        return PublicTransferResponse.from(order, false);
    }

    public PublicTransferResponse cancelTransfer(String transferId) {
        TransferOrder order = findTransferOrThrow(transferId);
        if (SETTLED_OR_LATER.contains(order.getStatus())) {
            throw new ConflictException("Paid or refunded transfers cannot be cancelled; issue a refund instead.");
        }
        if (order.getStatus() == TransferStatus.CANCELLED) {
            return PublicTransferResponse.from(order, true);
        }

        order.setStatus(TransferStatus.CANCELLED);
        order.setUpdatedAt(Instant.now());
        TransferOrder saved = transferRepository.save(order);

        ledgerRepository.save(new LedgerEntry(
                saved.getId(),
                LedgerEntryType.TRANSFER_CANCELLED,
                0L,
                saved.getSourceCurrency(),
                saved.getStripePaymentIntentId(),
                "Transfer cancelled before payment completion"
        ));

        return PublicTransferResponse.from(saved, false);
    }

    public TransferOrder markCollectedAndDispatched(TransferOrder order, String referenceId, String sourceNote) {
        if (SETTLED_OR_LATER.contains(order.getStatus())) {
            return order;
        }
        if (ledgerRepository.existsByTransferIdAndTypeAndStripeReference(
                order.getId(), LedgerEntryType.SOURCE_CAPTURED, referenceId)) {
            return order;
        }

        order.setStatus(TransferStatus.PAYOUT_COMPLETED);
        order.setLastError(null);
        order.setUpdatedAt(Instant.now());
        TransferOrder saved = transferRepository.save(order);

        ledgerRepository.save(new LedgerEntry(
                saved.getId(),
                LedgerEntryType.SOURCE_CAPTURED,
                saved.getSendAmountMinor(),
                saved.getSourceCurrency(),
                referenceId,
                sourceNote + ": collected funds in " + saved.getSourceCurrency().toUpperCase(Locale.ROOT)
        ));

        if (saved.getFeeMinor() > 0) {
            ledgerRepository.save(new LedgerEntry(
                    saved.getId(),
                    LedgerEntryType.FEE_CHARGED,
                    -saved.getFeeMinor(),
                    saved.getSourceCurrency(),
                    referenceId,
                    "Transparent cross-border gateway & FX fee (0.65%)"
            ));
        }

        if (!saved.getSourceCurrency().equalsIgnoreCase(saved.getTargetCurrency())) {
            ledgerRepository.save(new LedgerEntry(
                    saved.getId(),
                    LedgerEntryType.FX_CONVERTED,
                    -saved.getConvertedSourceMinor(),
                    saved.getSourceCurrency(),
                    referenceId,
                    "Converted at locked mid-market rate " + saved.getFxRate().toPlainString()
            ));
        }

        String payoutTarget = "UPI".equalsIgnoreCase(saved.getRecipientDeliveryRail())
                ? "UPI " + saved.getRecipientUpiId()
                : (saved.getRecipientBankName() + " " + saved.getRecipientBankRefMasked());

        String payoutRef = saved.getUpiTransactionRef() != null
                ? saved.getUpiTransactionRef()
                : "sim_payout_" + saved.getId();

        ledgerRepository.save(new LedgerEntry(
                saved.getId(),
                LedgerEntryType.PAYOUT_DISPATCHED,
                saved.getReceiveAmountMinor(),
                saved.getTargetCurrency(),
                payoutRef,
                "Payout recorded for " + saved.getRecipientName() + " (" + payoutTarget + ", " + saved.getRecipientCountry() + ")"
        ));

        return saved;
    }

    public TransferOrder markPaymentFailed(TransferOrder order, String stripePiId, String errorMessage) {
        if (SETTLED_OR_LATER.contains(order.getStatus()) || order.getStatus() == TransferStatus.CANCELLED) {
            return order;
        }
        String sanitized = (errorMessage == null || errorMessage.isBlank())
                ? "Payment attempt did not complete"
                : errorMessage;
        order.setLastError(sanitized);
        order.setUpdatedAt(Instant.now());
        TransferOrder saved = transferRepository.save(order);

        ledgerRepository.save(new LedgerEntry(
                saved.getId(),
                LedgerEntryType.PAYMENT_FAILED,
                0L,
                saved.getSourceCurrency(),
                stripePiId,
                sanitized
        ));
        return saved;
    }

    public TransferDetailsResponse getTransferDetails(String transferId) {
        TransferOrder order = findTransferOrThrow(transferId);
        List<LedgerEntry> ledger = ledgerRepository.findByTransferIdOrderByCreatedAtAsc(transferId);
        return TransferDetailsResponse.from(order, ledger);
    }

    public DashboardResponse getDashboard() {
        List<TransferOrder> transfers = transferRepository.findAllByOrderByCreatedAtDesc();
        List<WebhookEventLog> webhookLogs = webhookEventRepository.findTop30ByOrderByReceivedAtDesc();

        long awaitingCount = 0;
        long completedCount = 0;
        long refundedCount = 0;
        Map<String, Long> volumeSentByCurrency = new LinkedHashMap<>();
        Map<String, Long> refundedByCurrency = new LinkedHashMap<>();

        for (TransferOrder order : transfers) {
            TransferStatus status = order.getStatus();
            if (status == TransferStatus.AWAITING_PAYMENT || status == TransferStatus.PAYMENT_PROCESSING) {
                awaitingCount++;
            } else if (status == TransferStatus.PAYOUT_COMPLETED || status == TransferStatus.FUNDS_COLLECTED) {
                completedCount++;
            } else if (status == TransferStatus.PARTIALLY_REFUNDED || status == TransferStatus.REFUNDED) {
                refundedCount++;
            }

            if (SETTLED_OR_LATER.contains(status)) {
                volumeSentByCurrency.merge(order.getSourceCurrency(), order.getSendAmountMinor(), Long::sum);
            }
            if (order.getRefundedSourceMinor() > 0) {
                refundedByCurrency.merge(order.getSourceCurrency(), order.getRefundedSourceMinor(), Long::sum);
            }
        }

        return new DashboardResponse(
                transfers.size(),
                awaitingCount,
                completedCount,
                refundedCount,
                volumeSentByCurrency,
                refundedByCurrency,
                transfers,
                webhookLogs
        );
    }

    public TransferOrder findTransferOrThrow(String transferId) {
        return transferRepository.findById(transferId)
                .orElseThrow(() -> new ResourceNotFoundException("Transfer not found: " + transferId));
    }

    private CorridorType resolveCorridor(CreateTransferRequest req, String sourceCurrency, String targetCurrency) {
        if (req.corridorType() != null) {
            return req.corridorType();
        }
        if ("inr".equals(sourceCurrency) && "inr".equals(targetCurrency)) {
            return CorridorType.INDIA_DOMESTIC_UPI;
        }
        if ("inr".equals(sourceCurrency)) {
            return CorridorType.INDIA_TO_INTERNATIONAL;
        }
        if ("inr".equals(targetCurrency)) {
            return CorridorType.INTERNATIONAL_TO_INDIA;
        }
        throw new IllegalArgumentException(
                "Supported corridors are India -> India, India -> International, and International -> India."
        );
    }

    private String normalizeDeliveryRail(String rawRail, CorridorType corridor, String recipientCountryCode) {
        if (rawRail == null || rawRail.isBlank()) {
            if (corridor == CorridorType.INDIA_DOMESTIC_UPI) {
                return "UPI";
            }
            if (corridor == CorridorType.INDIA_TO_INTERNATIONAL && !fxQuoteService.supportsUpiCountry(recipientCountryCode)) {
                return "BANK_ACCOUNT";
            }
            return "BANK_ACCOUNT";
        }
        String clean = rawRail.trim().toUpperCase(Locale.ROOT);
        if (!"UPI".equals(clean) && !"BANK_ACCOUNT".equals(clean)) {
            throw new IllegalArgumentException("Recipient delivery rail must be UPI or BANK_ACCOUNT");
        }
        return clean;
    }

    private void validateCorridorRules(
            CreateTransferRequest req,
            CorridorType corridor,
            CountryCurrency senderCountryInfo,
            CountryCurrency recipientCountryInfo,
            String rail,
            String sourceCurrency,
            String targetCurrency
    ) {
        String senderCode = senderCountryInfo.countryCode();
        String recipientCode = recipientCountryInfo.countryCode();

        if (corridor == CorridorType.INDIA_DOMESTIC_UPI) {
            if (!"IN".equalsIgnoreCase(senderCode) || !"IN".equalsIgnoreCase(recipientCode)) {
                throw new IllegalArgumentException("India Domestic UPI requires both sender and receiver in India.");
            }
            if (!"inr".equals(sourceCurrency) || !"inr".equals(targetCurrency)) {
                throw new IllegalArgumentException("India Domestic UPI must use INR -> INR.");
            }
            validateRecipientRailFields(req, rail);
            return;
        }

        if (corridor == CorridorType.INDIA_TO_INTERNATIONAL) {
            if (!"IN".equalsIgnoreCase(senderCode) || !"inr".equals(sourceCurrency)) {
                throw new IllegalArgumentException("India -> International transfers must be sent from India in INR.");
            }
            if ("IN".equalsIgnoreCase(recipientCode) || "inr".equals(targetCurrency)) {
                throw new IllegalArgumentException("Choose an international destination country and currency.");
            }
            boolean destinationHasUpi = fxQuoteService.supportsUpiCountry(recipientCode); // True only for Singapore here
            if ("UPI".equals(rail) && !destinationHasUpi) {
                throw new IllegalArgumentException(
                        "UPI works only in India and Singapore. Enter full receiver bank account details for "
                                + recipientCountryInfo.countryName() + "."
                );
            }
            validateRecipientRailFields(req, rail);
            return;
        }

        // CorridorType.INTERNATIONAL_TO_INDIA
        if ("IN".equalsIgnoreCase(senderCode) || "inr".equals(sourceCurrency)) {
            throw new IllegalArgumentException("International -> India transfers must originate outside India.");
        }
        if (!"IN".equalsIgnoreCase(recipientCode) || !"inr".equals(targetCurrency)) {
            throw new IllegalArgumentException("International -> India transfers must deliver INR to India.");
        }
        validateRecipientRailFields(req, rail);
    }

    private void validateRecipientRailFields(CreateTransferRequest req, String rail) {
        if ("UPI".equals(rail)) {
            String upi = cleanOrNull(req.recipientUpiId());
            if (upi == null || !upi.contains("@") || upi.contains(" ")) {
                throw new IllegalArgumentException("Enter a valid receiver UPI ID (for example: name@upipay).");
            }
            return;
        }
        if (isBlank(req.recipientBankName()) || isBlank(req.recipientRoutingCode())
                || isBlank(req.recipientBankRef()) || req.recipientBankRef().trim().length() < 4) {
            throw new IllegalArgumentException(
                    "Full receiver bank details (bank name, account/IBAN >= 4 chars, and IFSC/SWIFT code) are required."
            );
        }
    }

    private PublicTransferResponse resolveExistingIdempotentTransfer(IdempotencyRecord existing, String requestHash) {
        if (!existing.getRequestHash().equals(requestHash)) {
            throw new ConflictException("Idempotency-Key was already used for a different transfer request");
        }
        TransferOrder order = findTransferOrThrow(existing.getTransferId());
        return PublicTransferResponse.from(order, true);
    }

    private String hashTransferRequest(
            CreateTransferRequest req,
            String normalizedSource,
            String normalizedTarget,
            CorridorType corridor,
            String deliveryRail
    ) {
        String sendPart = req.sendAmount() != null ? req.sendAmount().stripTrailingZeros().toPlainString() : "null";
        String receivePart = req.receiveAmount() != null ? req.receiveAmount().stripTrailingZeros().toPlainString() : "null";
        String canonical = String.join("|",
                String.valueOf(req.senderUserId()),
                req.senderName().trim(),
                req.senderCountry().trim(),
                corridor.name(),
                req.recipientName().trim(),
                req.recipientCountry().trim(),
                deliveryRail,
                String.valueOf(req.recipientBankRef()),
                String.valueOf(req.recipientUpiId()),
                req.purpose().trim(),
                normalizedSource,
                normalizedTarget,
                sendPart,
                receivePart
        );
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String cleanOrNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    private static String cleanUpperOrNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim().toUpperCase(Locale.ROOT);
    }
}
