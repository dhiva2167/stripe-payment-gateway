package payment_gateway_integration.Payment.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import payment_gateway_integration.Payment.dto.response.CorridorResponse;
import payment_gateway_integration.Payment.dto.response.CorridorResponse.CountryCurrency;
import payment_gateway_integration.Payment.dto.response.FxQuoteResponse;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Calculates live international FX quotes, transparent fees, and 15-minute rate locks.
 * Supports bidirectional conversion ("You send" or "Recipient gets") with safe minor-unit math.
 */
@Service
public class FxQuoteService {

    public static final Duration QUOTE_LOCK_DURATION = Duration.ofMinutes(15);
    private static final BigDecimal FEE_RATE = new BigDecimal("0.0065"); // 0.65% transparent gateway fee
    private static final BigDecimal ONE_MINUS_FEE = BigDecimal.ONE.subtract(FEE_RATE);

    private static final List<CountryCurrency> CORRIDORS = List.of(
            new CountryCurrency("US", "United States", "usd", "US Dollar", "US"),
            new CountryCurrency("IN", "India", "inr", "Indian Rupee", "IN"),
            new CountryCurrency("EU", "Eurozone", "eur", "Euro", "EU"),
            new CountryCurrency("GB", "United Kingdom", "gbp", "British Pound", "GB"),
            new CountryCurrency("JP", "Japan", "jpy", "Japanese Yen", "JP"),
            new CountryCurrency("AU", "Australia", "aud", "Australian Dollar", "AU"),
            new CountryCurrency("CA", "Canada", "cad", "Canadian Dollar", "CA"),
            new CountryCurrency("SG", "Singapore", "sgd", "Singapore Dollar", "SG")
    );

    // Reference mid-market units per 1.00 USD
    private static final Map<String, BigDecimal> USD_RATES;

    static {
        Map<String, BigDecimal> rates = new LinkedHashMap<>();
        rates.put("usd", new BigDecimal("1.0000"));
        rates.put("inr", new BigDecimal("84.5000"));
        rates.put("eur", new BigDecimal("0.9200"));
        rates.put("gbp", new BigDecimal("0.7900"));
        rates.put("jpy", new BigDecimal("153.5000"));
        rates.put("aud", new BigDecimal("1.5400"));
        rates.put("cad", new BigDecimal("1.3900"));
        rates.put("sgd", new BigDecimal("1.3400"));
        USD_RATES = Map.copyOf(rates);
    }

    private final Clock clock;

    @Autowired
    public FxQuoteService() {
        this(Clock.systemUTC());
    }

    FxQuoteService(Clock clock) {
        this.clock = clock;
    }

    public CorridorResponse getSupportedCorridors() {
        return new CorridorResponse(CORRIDORS, USD_RATES);
    }

    public CountryCurrency findCountry(String countryCodeOrName) {
        if (countryCodeOrName == null || countryCodeOrName.isBlank()) {
            throw new IllegalArgumentException("Country is required");
        }
        String query = countryCodeOrName.trim();
        return CORRIDORS.stream()
                .filter(c -> c.countryCode().equalsIgnoreCase(query)
                        || c.countryName().equalsIgnoreCase(query))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unsupported country: " + countryCodeOrName));
    }

    public boolean supportsUpiCountry(String countryCodeOrName) {
        if (countryCodeOrName == null || countryCodeOrName.isBlank()) {
            return false;
        }
        String code = findCountry(countryCodeOrName).countryCode();
        return "IN".equalsIgnoreCase(code) || "SG".equalsIgnoreCase(code);
    }

    public String normalizeCurrency(String currency) {
        if (currency == null || currency.isBlank()) {
            throw new IllegalArgumentException("Currency code is required");
        }
        String normalized = currency.trim().toLowerCase(Locale.ROOT);
        if (!USD_RATES.containsKey(normalized)) {
            throw new IllegalArgumentException("Unsupported currency: " + currency);
        }
        return normalized;
    }

    public boolean isZeroDecimal(String currency) {
        return "jpy".equals(normalizeCurrency(currency));
    }

    public FxQuoteResponse calculateQuote(
            String sourceCurrencyRaw,
            String targetCurrencyRaw,
            BigDecimal sendAmountMajor,
            BigDecimal receiveAmountMajor
    ) {
        String source = normalizeCurrency(sourceCurrencyRaw);
        String target = normalizeCurrency(targetCurrencyRaw);
        BigDecimal fxRate = computeCrossRate(source, target);

        long sendAmountMinor;
        long feeMinor;
        long convertedSourceMinor;
        long receiveAmountMinor;

        if (source.equals(target)) {
            long domesticMinor;
            if (sendAmountMajor != null && sendAmountMajor.compareTo(BigDecimal.ZERO) > 0) {
                domesticMinor = toMinorUnits(sendAmountMajor, source);
            } else if (receiveAmountMajor != null && receiveAmountMajor.compareTo(BigDecimal.ZERO) > 0) {
                domesticMinor = toMinorUnits(receiveAmountMajor, target);
            } else {
                throw new IllegalArgumentException("Provide either a positive sendAmount or receiveAmount");
            }
            validatePositiveConversion(domesticMinor, domesticMinor, source);
            return new FxQuoteResponse(
                    source,
                    target,
                    domesticMinor,
                    0L,
                    domesticMinor,
                    domesticMinor,
                    BigDecimal.ONE.setScale(6, RoundingMode.HALF_UP),
                    Instant.now(clock).plus(QUOTE_LOCK_DURATION)
            );
        }

        if (sendAmountMajor != null && sendAmountMajor.compareTo(BigDecimal.ZERO) > 0) {
            sendAmountMinor = toMinorUnits(sendAmountMajor, source);
            feeMinor = computeFeeMinor(sendAmountMinor);
            convertedSourceMinor = sendAmountMinor - feeMinor;
            validatePositiveConversion(sendAmountMinor, convertedSourceMinor, source);
            receiveAmountMinor = convertSourceMinorToTargetMinor(convertedSourceMinor, source, target, fxRate);
        } else if (receiveAmountMajor != null && receiveAmountMajor.compareTo(BigDecimal.ZERO) > 0) {
            long requestedReceiveMinor = toMinorUnits(receiveAmountMajor, target);
            BigDecimal requestedReceiveMajor = toMajorUnits(requestedReceiveMinor, target);
            BigDecimal convertedSourceMajor = requestedReceiveMajor.divide(fxRate, 8, RoundingMode.HALF_UP);
            convertedSourceMinor = toMinorUnits(convertedSourceMajor, source);
            if (convertedSourceMinor <= 0) {
                throw new IllegalArgumentException("Receive amount is too small to convert cleanly");
            }
            sendAmountMinor = BigDecimal.valueOf(convertedSourceMinor)
                    .divide(ONE_MINUS_FEE, 0, RoundingMode.HALF_UP)
                    .longValueExact();
            feeMinor = computeFeeMinor(sendAmountMinor);
            convertedSourceMinor = sendAmountMinor - feeMinor;
            validatePositiveConversion(sendAmountMinor, convertedSourceMinor, source);
            receiveAmountMinor = convertSourceMinorToTargetMinor(convertedSourceMinor, source, target, fxRate);
        } else {
            throw new IllegalArgumentException("Provide either a positive sendAmount or receiveAmount");
        }

        if (receiveAmountMinor <= 0) {
            throw new IllegalArgumentException("Converted receive amount must be greater than zero");
        }

        Instant expiresAt = Instant.now(clock).plus(QUOTE_LOCK_DURATION);
        return new FxQuoteResponse(
                source,
                target,
                sendAmountMinor,
                feeMinor,
                convertedSourceMinor,
                receiveAmountMinor,
                fxRate,
                expiresAt
        );
    }

    public FxQuoteResponse quoteFromSendMinor(String sourceCurrencyRaw, String targetCurrencyRaw, long sendAmountMinor) {
        String source = normalizeCurrency(sourceCurrencyRaw);
        BigDecimal sendMajor = toMajorUnits(sendAmountMinor, source);
        return calculateQuote(source, targetCurrencyRaw, sendMajor, null);
    }

    public BigDecimal computeCrossRate(String sourceCurrency, String targetCurrency) {
        String source = normalizeCurrency(sourceCurrency);
        String target = normalizeCurrency(targetCurrency);
        if (source.equals(target)) {
            return BigDecimal.ONE.setScale(6, RoundingMode.HALF_UP);
        }
        return USD_RATES.get(target).divide(USD_RATES.get(source), 6, RoundingMode.HALF_UP);
    }

    public long toMinorUnits(BigDecimal majorAmount, String currency) {
        int scale = isZeroDecimal(currency) ? 0 : 2;
        BigDecimal factor = scale == 0 ? BigDecimal.ONE : BigDecimal.valueOf(100);
        return majorAmount.multiply(factor).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    public BigDecimal toMajorUnits(long minorAmount, String currency) {
        int scale = isZeroDecimal(currency) ? 0 : 2;
        return BigDecimal.valueOf(minorAmount, scale);
    }

    public String maskAccountReference(String rawRef) {
        if (rawRef == null || rawRef.trim().length() < 4) {
            throw new IllegalArgumentException("Recipient bank/account reference must be at least 4 characters");
        }
        String trimmed = rawRef.trim();
        String last4 = trimmed.substring(trimmed.length() - 4);
        return "****" + last4;
    }

    private long computeFeeMinor(long sendAmountMinor) {
        long percentFee = BigDecimal.valueOf(sendAmountMinor)
                .multiply(FEE_RATE)
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();
        return Math.max(1L, percentFee);
    }

    private long convertSourceMinorToTargetMinor(
            long convertedSourceMinor,
            String sourceCurrency,
            String targetCurrency,
            BigDecimal fxRate
    ) {
        BigDecimal sourceMajor = toMajorUnits(convertedSourceMinor, sourceCurrency);
        BigDecimal targetMajor = sourceMajor.multiply(fxRate);
        return toMinorUnits(targetMajor, targetCurrency);
    }

    private void validatePositiveConversion(long sendAmountMinor, long convertedSourceMinor, String sourceCurrency) {
        long minAllowedMinor = 100L; // Minimum 1.00 USD/EUR/INR or 100 JPY so Stripe minimum + FX precision hold
        if (sendAmountMinor < minAllowedMinor || convertedSourceMinor <= 0) {
            throw new IllegalArgumentException(
                    "Send amount is below the minimum transferable amount for " + sourceCurrency.toUpperCase(Locale.ROOT)
            );
        }
    }
}
