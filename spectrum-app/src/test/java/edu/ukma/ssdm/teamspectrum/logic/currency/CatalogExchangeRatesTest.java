/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.currency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import edu.ukma.ssdm.teamspectrum.logic.currency.CurrencyFetchResult.CurrencyFetchFail;
import edu.ukma.ssdm.teamspectrum.logic.currency.CurrencyFetchResult.CurrencyFetchSuccess;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class CatalogExchangeRatesTest {
  private static final Currency USD = Currency.getInstance("USD");
  private static final Currency EUR = Currency.getInstance("EUR");
  private static final Currency GBP = Currency.getInstance("GBP");

  private final CurrencyRateService rates = mock(CurrencyRateService.class);
  private final CatalogExchangeRates exchangeRates = new CatalogExchangeRates(rates);

  @Test
  void returnsAllRequestedRatesOnSuccess() {
    var euroRate = new BigDecimal("1.25");
    var poundRate = new BigDecimal("1.30");
    when(rates.getRates(EUR, Set.of(USD))).thenReturn(Map.of(USD, euroRate));
    when(rates.getRates(GBP, Set.of(USD))).thenReturn(Map.of(USD, poundRate));

    assertEquals(
        new CurrencyFetchSuccess(Map.of("EUR", euroRate, "GBP", poundRate)),
        exchangeRates.ratesFor(Set.of("EUR", "GBP")));
  }

  @Test
  void failsWhenAnyRequestedRateIsMissing() {
    when(rates.getRates(EUR, Set.of(USD))).thenReturn(Map.of(USD, new BigDecimal("1.25")));
    when(rates.getRates(GBP, Set.of(USD))).thenReturn(Map.of());

    assertEquals(new CurrencyFetchFail(), exchangeRates.ratesFor(Set.of("EUR", "GBP")));
  }
}
