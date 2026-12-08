/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.currency;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jboss.logging.Logger;

@ApplicationScoped
public class CatalogExchangeRates {
  public static final String CURRENCY = "USD";

  private static final Currency CATALOG_CURRENCY = Currency.getInstance(CURRENCY);
  private static final Logger LOG = Logger.getLogger(CatalogExchangeRates.class);
  private final CurrencyRateService rates;

  @Inject
  public CatalogExchangeRates(CurrencyRateService rates) {
    this.rates = rates;
  }

  /** Includes an entry with a null value for each unavailable currency. */
  public Map<String, BigDecimal> ratesFor(Set<String> currencies) {
    Map<String, BigDecimal> result = new HashMap<>();
    for (String currency : currencies) {
      result.put(currency, rateFor(currency));
    }
    return result;
  }

  private BigDecimal rateFor(String currency) {
    try {
      Currency source = Currency.getInstance(currency.strip().toUpperCase(Locale.ROOT));
      return rates.getRates(source, Set.of(CATALOG_CURRENCY)).get(CATALOG_CURRENCY);
    } catch (ExchangeRateException | IllegalArgumentException failure) {
      if (Thread.currentThread().isInterrupted()) {
        throw failure;
      }
      LOG.debugf(failure, "Catalog rate unavailable for %s", currency);
      return null;
    }
  }
}
