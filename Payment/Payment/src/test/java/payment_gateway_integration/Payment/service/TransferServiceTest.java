package payment_gateway_integration.Payment.service;

import com.stripe.exception.StripeException;
import com.stripe.model.PaymentIntent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import payment_gateway_integration.Payment.client.StripeGatewayClient;
import payment_gateway_integration.Payment.dto.request.CreateTransferRequest;
import payment_gateway_integration.Payment.dto.response.PublicTransferResponse;
import payment_gateway_integration.Payment.dto.response.StartPaymentResponse;
import payment_gateway_integration.Payment.exception.ConflictException;
import payment_gateway_integration.Payment.model.CorridorType;
import payment_gateway_integration.Payment.model.LedgerEntry;
import payment_gateway_integration.Payment.model.LedgerEntryType;
import payment_gateway_integration.Payment.model.TransferOrder;
import payment_gateway_integration.Payment.model.TransferStatus;
import payment_gateway_integration.Payment.model.UserProfile;
import payment_gateway_integration.Payment.repository.IdempotencyRepository;
import payment_gateway_integration.Payment.repository.LedgerEntryRepository;
import payment_gateway_integration.Payment.repository.TransferOrderRepository;
import payment_gateway_integration.Payment.repository.UserProfileRepository;
import payment_gateway_integration.Payment.repository.WebhookEventRepository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TransferServiceTest {

    @Mock
    private TransferOrderRepository transferRepository;
    @Mock
    private LedgerEntryRepository ledgerRepository;
    @Mock
    private IdempotencyRepository idempotencyRepository;
    @Mock
    private WebhookEventRepository webhookEventRepository;
    @Mock
    private UserProfileRepository userProfileRepository;
    @Mock
    private StripeGatewayClient stripeClient;

    private FxQuoteService fxQuoteService;
    private UserProfileService userProfileService;
    private TransferService transferService;

    @BeforeEach
    void setUp() {
        fxQuoteService = new FxQuoteService();
        userProfileService = new UserProfileService(userProfileRepository, fxQuoteService);
        transferService = new TransferService(
                transferRepository,
                ledgerRepository,
                idempotencyRepository,
                webhookEventRepository,
                userProfileService,
                fxQuoteService,
                stripeClient
        );
    }

    @Test
    void processesIndiaDomesticUpiWithZeroFeeAndPinCheck() {
        UserProfile sender = buildIndiaSender();
        when(userProfileRepository.findById("usr_in_1")).thenReturn(Optional.of(sender));
        when(idempotencyRepository.findByIdempotencyKey("idem-dom")).thenReturn(Optional.empty());
        wireInMemoryStore();

        CreateTransferRequest request = new CreateTransferRequest(
                "usr_in_1", "Arjun Mehta", "India", CorridorType.INDIA_DOMESTIC_UPI,
                "Priya Nair", "India", "UPI", null, null, null, "priya@upipay",
                "Dinner split", "inr", "inr", new BigDecimal("500.00"), null
        );

        PublicTransferResponse created = transferService.createTransfer(request, "idem-dom");
        assertEquals(0L, created.feeMinor());
        assertEquals(50_000L, created.receiveAmountMinor());
        assertEquals(CorridorType.INDIA_DOMESTIC_UPI, created.corridorType());

        // Wrong PIN rejected cleanly
        assertThrows(IllegalArgumentException.class, () -> transferService.payWithUpi(created.id(), "9999"));

        // Correct PIN settles instantly with UTR
        PublicTransferResponse paid = transferService.payWithUpi(created.id(), "1234");
        assertEquals(TransferStatus.PAYOUT_COMPLETED, paid.status());
        assertEquals("UPI", paid.paymentMethod());
        assertNotNull(paid.upiTransactionRef());
        assertTrue(paid.upiTransactionRef().startsWith("UTR"));

        // Domestic INR->INR writes 3 entries: TRANSFER_CREATED, SOURCE_CAPTURED, PAYOUT_DISPATCHED (no fee/FX noise)
        verify(ledgerRepository, times(3)).save(any(LedgerEntry.class));
    }

    @Test
    void enforcesBankDetailsForNonSingaporeInternationalAndAllowsUpiForSingapore() {
        when(idempotencyRepository.findByIdempotencyKey(anyString())).thenReturn(Optional.empty());
        when(transferRepository.save(any(TransferOrder.class))).thenAnswer(inv -> inv.getArgument(0));

        // 1. India -> US attempting UPI rail must fail clearly
        CreateTransferRequest badUsViaUpi = new CreateTransferRequest(
                null, "Arjun Mehta", "India", CorridorType.INDIA_TO_INTERNATIONAL,
                "Liam Carter", "United States", "UPI", null, null, null, "liam@upi",
                "Consulting fee", "inr", "usd", new BigDecimal("10000.00"), null
        );
        assertThrows(IllegalArgumentException.class, () -> transferService.createTransfer(badUsViaUpi, "idem-bad-us"));

        // 2. India -> US missing SWIFT / bank account must fail
        CreateTransferRequest missingBankUs = new CreateTransferRequest(
                null, "Arjun Mehta", "India", CorridorType.INDIA_TO_INTERNATIONAL,
                "Liam Carter", "United States", "BANK_ACCOUNT", "Chase Bank", "123", "", null,
                "Consulting fee", "inr", "usd", new BigDecimal("10000.00"), null
        );
        assertThrows(IllegalArgumentException.class, () -> transferService.createTransfer(missingBankUs, "idem-bad-bank"));

        // 3. India -> US with full receiver bank details succeeds cleanly
        CreateTransferRequest goodUs = new CreateTransferRequest(
                null, "Arjun Mehta", "India", CorridorType.INDIA_TO_INTERNATIONAL,
                "Liam Carter", "United States", "BANK_ACCOUNT", "Chase Bank", "449900118877", "CHASUS33", null,
                "Consulting fee", "inr", "usd", new BigDecimal("10000.00"), null
        );
        PublicTransferResponse savedUs = transferService.createTransfer(goodUs, "idem-good-us");
        assertEquals("BANK_ACCOUNT", savedUs.recipientDeliveryRail());
        assertEquals("****8877", savedUs.recipientBankRefMasked());

        // 4. India -> Singapore DOES allow UPI rail (since UPI works in India & Singapore)
        CreateTransferRequest goodSg = new CreateTransferRequest(
                null, "Arjun Mehta", "India", CorridorType.INDIA_TO_INTERNATIONAL,
                "Mei Tan", "Singapore", "UPI", null, null, null, "mei@upisg",
                "Family Support", "inr", "sgd", new BigDecimal("10000.00"), null
        );
        PublicTransferResponse savedSg = transferService.createTransfer(goodSg, "idem-good-sg");
        assertEquals("UPI", savedSg.recipientDeliveryRail());
        assertEquals("mei@upisg", savedSg.recipientUpiId());
    }

    @Test
    void supportsInternationalToIndiaUpiWithQuoteExpiryRefreshAndMultiCurrencyLedger() throws StripeException {
        CreateTransferRequest intlToIndia = new CreateTransferRequest(
                null, "Liam Carter", "United States", CorridorType.INTERNATIONAL_TO_INDIA,
                "Priya Nair", "India", "UPI", null, null, null, "priya@upipay",
                "Family Support", "usd", "inr", new BigDecimal("100.00"), null
        );

        when(idempotencyRepository.findByIdempotencyKey("idem-intl")).thenReturn(Optional.empty());
        wireInMemoryStore();

        PublicTransferResponse created = transferService.createTransfer(intlToIndia, "idem-intl");
        assertEquals(CorridorType.INTERNATIONAL_TO_INDIA, created.corridorType());
        assertEquals("priya@upipay", created.recipientUpiId());

        // Simulate quote expiry and verify 409 Conflict until refreshed
        TransferOrder stored = transferRepository.findById(created.id()).orElseThrow();
        stored.setQuoteExpiresAt(Instant.now().minusSeconds(60));
        assertThrows(ConflictException.class, () -> transferService.startPayment(created.id()));

        PublicTransferResponse refreshed = transferService.refreshQuote(created.id());
        assertEquals(TransferStatus.AWAITING_PAYMENT, refreshed.status());

        PaymentIntent mockPi = mock(PaymentIntent.class);
        when(mockPi.getId()).thenReturn("pi_us_in_1");
        when(mockPi.getClientSecret()).thenReturn("pi_us_in_1_secret");
        when(mockPi.getStatus()).thenReturn("succeeded");
        when(stripeClient.createPaymentIntent(anyLong(), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(mockPi);
        when(stripeClient.retrievePaymentIntent("pi_us_in_1")).thenReturn(mockPi);

        StartPaymentResponse started = transferService.startPayment(created.id());
        assertFalse(started.reusedExistingIntent());

        PublicTransferResponse verified = transferService.verifyWithStripe(created.id());
        assertEquals(TransferStatus.PAYOUT_COMPLETED, verified.status());

        ArgumentCaptor<LedgerEntry> entries = ArgumentCaptor.forClass(LedgerEntry.class);
        verify(ledgerRepository, atLeast(5)).save(entries.capture());
        List<LedgerEntryType> types = entries.getAllValues().stream().map(LedgerEntry::getType).toList();
        assertTrue(types.contains(LedgerEntryType.SOURCE_CAPTURED));
        assertTrue(types.contains(LedgerEntryType.FEE_CHARGED));
        assertTrue(types.contains(LedgerEntryType.FX_CONVERTED));
        assertTrue(types.contains(LedgerEntryType.PAYOUT_DISPATCHED));
    }

    private void wireInMemoryStore() {
        Map<String, TransferOrder> fakeDb = new HashMap<>();
        when(transferRepository.save(any(TransferOrder.class))).thenAnswer(inv -> {
            TransferOrder order = inv.getArgument(0);
            fakeDb.put(order.getId(), order);
            return order;
        });
        when(transferRepository.findById(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(fakeDb.get(inv.getArgument(0))));
    }

    private UserProfile buildIndiaSender() {
        UserProfile sender = new UserProfile();
        sender.setId("usr_in_1");
        sender.setFullName("Arjun Mehta");
        sender.setEmail("arjun@demo.in");
        sender.setResidencyCountry("India");
        sender.setCountryCode("IN");
        sender.setHomeCurrency("inr");
        sender.setUpiId("arjun@upipay");
        sender.setHasUpiEnabled(true);
        // Same SHA-256 hash as UserProfileService.hashPin("1234")
        sender.setUpiPinHash(hashPinForTest("1234"));
        return sender;
    }

    private String hashPinForTest(String pin) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(("wiseflow-upi:" + pin).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
