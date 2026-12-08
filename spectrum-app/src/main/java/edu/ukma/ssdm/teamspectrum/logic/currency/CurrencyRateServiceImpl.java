/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.currency;

import edu.ukma.ssdm.teamspectrum.logic.currency.CacheFetchResult.FetchResultSuccess;
import edu.ukma.ssdm.teamspectrum.logic.currency.CacheFetchResult.Miss;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.Map;
import java.util.Set;

@ApplicationScoped
public class CurrencyRateServiceImpl implements CurrencyRateService {
  private final CurrencyRateCache cache;
  private final ExchangeRateClient client;

  @Inject
  public CurrencyRateServiceImpl(CurrencyRateCache cache, ExchangeRateClient client) {
    this.cache = cache;
    this.client = client;
  }

  @Override
  public Map<Currency, BigDecimal> getRates(Currency from, Set<Currency> to) {
    return switch (cache.getRates(from, to)) {
      case FetchResultSuccess(var rates) -> rates;
      case Miss() -> fetchAndSave(from, to);
    };
  }

  private Map<Currency, BigDecimal> fetchAndSave(Currency from, Set<Currency> to) {
    Map<Currency, BigDecimal> rates = Map.copyOf(client.fetchRates(from, to));
    cache.save(from, rates);
    return rates;
  }
}
