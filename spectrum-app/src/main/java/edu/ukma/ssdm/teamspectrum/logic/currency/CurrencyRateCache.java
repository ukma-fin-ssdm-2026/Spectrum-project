/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.currency;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Map;
import java.util.Set;

public interface CurrencyRateCache {
  /** Saves the supplied rates, replacing any existing rates for the same currency pairs. */
  void save(Currency from, Map<Currency, BigDecimal> rates);

  /** Returns rates for the requested currencies if every rate is cached. */
  CacheFetchResult<Map<Currency, BigDecimal>> getRates(Currency from, Set<Currency> to);
}
