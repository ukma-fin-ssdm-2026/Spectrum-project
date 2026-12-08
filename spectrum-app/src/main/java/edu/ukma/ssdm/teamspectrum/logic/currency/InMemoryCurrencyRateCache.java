/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.currency;

import edu.ukma.ssdm.teamspectrum.logic.currency.CacheFetchResult.FetchResultSuccess;
import edu.ukma.ssdm.teamspectrum.logic.currency.CacheFetchResult.Miss;
import jakarta.enterprise.context.ApplicationScoped;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import java.util.stream.Collectors;

@ApplicationScoped
public class InMemoryCurrencyRateCache implements CurrencyRateCache {
  private final ConcurrentMap<Currency, Map<Currency, BigDecimal>> ratesByBase =
      new ConcurrentHashMap<>();

  @Override
  public void save(Currency from, Map<Currency, BigDecimal> rates) {
    ratesByBase.compute(
        from,
        (base, existingRates) -> {
          if (existingRates == null) {
            return Map.copyOf(rates);
          }
          Map<Currency, BigDecimal> mergedRates = new HashMap<>(existingRates);
          mergedRates.putAll(rates);
          return Map.copyOf(mergedRates);
        });
  }

  @Override
  public CacheFetchResult<Map<Currency, BigDecimal>> getRates(Currency from, Set<Currency> to) {
    Map<Currency, BigDecimal> cachedRates = ratesByBase.getOrDefault(from, Map.of());
    if (!cachedRates.keySet().containsAll(to)) {
      return new Miss<>();
    }
    Map<Currency, BigDecimal> requestedRates =
        to.stream().collect(Collectors.toUnmodifiableMap(Function.identity(), cachedRates::get));
    return new FetchResultSuccess<>(requestedRates);
  }
}
