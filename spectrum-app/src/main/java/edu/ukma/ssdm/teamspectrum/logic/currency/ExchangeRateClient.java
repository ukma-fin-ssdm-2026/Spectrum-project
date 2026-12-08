/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.currency;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Map;
import java.util.Set;

public interface ExchangeRateClient {
  /**
   * Fetches the latest available number of units of {@code toCurrency} per unit of {@code
   * fromCurrency}.
   *
   * @throws ExchangeRateException if the rate cannot be fetched
   */
  BigDecimal fetchRate(Currency fromCurrency, Currency toCurrency);

  /**
   * Fetches the latest available rates from the base currency, keyed by requested target currency.
   *
   * @throws ExchangeRateException if any requested rate cannot be fetched
   */
  Map<Currency, BigDecimal> fetchRates(Currency fromCurrency, Set<Currency> toCurrencies);
}
