/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.currency;

import java.math.BigDecimal;
import java.util.Map;

public sealed interface CurrencyFetchResult {
  record CurrencyFetchSuccess(Map<String, BigDecimal> rates) implements CurrencyFetchResult {
    public CurrencyFetchSuccess {
      rates = Map.copyOf(rates);
    }
  }

  record CurrencyFetchFail() implements CurrencyFetchResult {}
}
