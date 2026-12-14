package payment_gateway_integration.Payment.dto.response;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Lists supported sender/recipient corridors and reference USD mid-market rates.
 */
public record CorridorResponse(
        List<CountryCurrency> countries,
        Map<String, BigDecimal> usdRates
) {
    public record CountryCurrency(
            String countryCode,
            String countryName,
            String currency,
            String currencyName,
            String flag
    ) {
    }
}
