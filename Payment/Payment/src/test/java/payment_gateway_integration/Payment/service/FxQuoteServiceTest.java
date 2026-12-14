package payment_gateway_integration.Payment.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import payment_gateway_integration.Payment.dto.response.FxQuoteResponse;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FxQuoteServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-13T10:00:00Z");
    private FxQuoteService fxQuoteService;

    @BeforeEach
    void setUp() {
        fxQuoteService = new FxQuoteService(Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
    }

    @Test
    void calculatesUsdToInrFromSendAmountWithFifteenMinuteLock() {
        FxQuoteResponse quote = fxQuoteService.calculateQuote("USD", "INR", new BigDecimal("1000.00"), null);

        assertEquals("usd", quote.sourceCurrency());
        assertEquals("inr", quote.targetCurrency());
        assertEquals(100_000L, quote.sendAmountMinor());
        assertEquals(650L, quote.feeMinor()); // 0.65% of $1,000.00 = $6.50
        assertEquals(99_350L, quote.convertedSourceMinor());
        assertEquals(8_395_075L, quote.receiveAmountMinor()); // $993.50 * 84.5000 = ₹83,950.75
        assertEquals(new BigDecimal("84.500000"), quote.fxRate());
        assertEquals(FIXED_NOW.plusSeconds(900), quote.expiresAt());
    }

    @Test
    void convertsUsdToZeroDecimalJpyWithoutScalingBug() {
        FxQuoteResponse quote = fxQuoteService.calculateQuote("usd", "jpy", new BigDecimal("100.00"), null);

        // $100.00 -> $0.65 fee -> $99.35 converted * 153.50 = 15250 JPY (zero-decimal minor unit)
        assertEquals(10_000L, quote.sendAmountMinor());
        assertEquals(65L, quote.feeMinor());
        assertEquals(9_935L, quote.convertedSourceMinor());
        assertEquals(15_250L, quote.receiveAmountMinor());
    }

    @Test
    void supportsReverseQuoteFromTargetReceiveAmount() {
        FxQuoteResponse quote = fxQuoteService.calculateQuote("USD", "INR", null, new BigDecimal("84500.00"));

        assertEquals("usd", quote.sourceCurrency());
        assertEquals("inr", quote.targetCurrency());
        // 84,500 INR / 84.5 = 1,000.00 USD converted + fee
        assertEquals(100_000L, quote.convertedSourceMinor());
        assertEquals(100_654L, quote.sendAmountMinor());
        assertEquals(654L, quote.feeMinor());
        assertEquals(8_450_000L, quote.receiveAmountMinor());
    }

    @Test
    void chargesZeroFeeForIndiaDomesticInrTransfer() {
        FxQuoteResponse quote = fxQuoteService.calculateQuote("INR", "INR", new BigDecimal("500.00"), null);

        assertEquals(50_000L, quote.sendAmountMinor());
        assertEquals(0L, quote.feeMinor());
        assertEquals(50_000L, quote.convertedSourceMinor());
        assertEquals(50_000L, quote.receiveAmountMinor());
        assertEquals(new BigDecimal("1.000000"), quote.fxRate());
    }

    @Test
    void masksRecipientAccountReferenceKeepingOnlyLastFourChars() {
        assertEquals("****1299", fxQuoteService.maskAccountReference("DE89370400440532011299"));
        assertEquals("****5678", fxQuoteService.maskAccountReference("  12345678  "));
        assertThrows(IllegalArgumentException.class, () -> fxQuoteService.maskAccountReference("123"));
    }

    @Test
    void rejectsUnsupportedCurrencyAndTooSmallAmounts() {
        assertThrows(IllegalArgumentException.class,
                () -> fxQuoteService.calculateQuote("XYZ", "USD", new BigDecimal("100"), null));
        assertThrows(IllegalArgumentException.class,
                () -> fxQuoteService.calculateQuote("USD", "INR", new BigDecimal("0.50"), null));
    }
}
