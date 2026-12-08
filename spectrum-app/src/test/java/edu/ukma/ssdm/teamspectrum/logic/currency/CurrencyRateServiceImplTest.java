/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.currency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import edu.ukma.ssdm.teamspectrum.logic.currency.CacheFetchResult.FetchResultSuccess;
import edu.ukma.ssdm.teamspectrum.logic.currency.CacheFetchResult.Miss;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class CurrencyRateServiceImplTest {
  private static final Currency USD = Currency.getInstance("USD");
  private static final Currency EUR = Currency.getInstance("EUR");
  private static final Currency GBP = Currency.getInstance("GBP");
  private static final Set<Currency> TARGETS = Set.of(EUR, GBP);
  private static final Map<Currency, BigDecimal> RATES =
      Map.of(EUR, new BigDecimal("0.92"), GBP, new BigDecimal("0.78"));

  private final CurrencyRateCache cache = mock(CurrencyRateCache.class);
  private final ExchangeRateClient client = mock(ExchangeRateClient.class);
  private final CurrencyRateService service = new CurrencyRateServiceImpl(cache, client);

  @Test
  void returnsCachedRatesWithoutCallingClientOrWritingToCache() {
    when(cache.getRates(USD, TARGETS)).thenReturn(new FetchResultSuccess<>(RATES));

    assertEquals(RATES, service.getRates(USD, TARGETS));
    verifyNoInteractions(client);
    verify(cache, never()).save(any(), any());
  }

  @Test
  void fetchesAndCachesAnImmutableSnapshotOnCacheMiss() {
    Map<Currency, BigDecimal> fetchedRates = new HashMap<>(RATES);
    when(cache.getRates(USD, TARGETS)).thenReturn(new Miss<>());
    when(client.fetchRates(USD, TARGETS)).thenReturn(fetchedRates);

    Map<Currency, BigDecimal> result = service.getRates(USD, TARGETS);
    fetchedRates.clear();

    assertEquals(RATES, result);
    assertThrows(UnsupportedOperationException.class, () -> result.put(EUR, BigDecimal.ONE));
    verify(client).fetchRates(USD, TARGETS);
    verify(cache).save(USD, RATES);
  }

  @Test
  void propagatesFetchFailureWithoutWritingToCache() {
    var failure = new ExchangeRateException("Exchange rate provider unavailable");
    when(cache.getRates(USD, TARGETS)).thenReturn(new Miss<>());
    when(client.fetchRates(USD, TARGETS)).thenThrow(failure);

    assertSame(
        failure, assertThrows(ExchangeRateException.class, () -> service.getRates(USD, TARGETS)));
    verify(cache, never()).save(any(), any());
  }
}
