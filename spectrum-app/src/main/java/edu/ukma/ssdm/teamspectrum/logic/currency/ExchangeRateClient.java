/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.currency;

import java.math.BigDecimal;

public interface ExchangeRateClient {
  /**
   * Fetches the latest available number of units of {@code toCurrency} per unit of {@code
   * fromCurrency}. Both arguments are ISO 4217 currency codes.
   *
   * @throws IllegalArgumentException if either code is invalid
   * @throws ExchangeRateException if the rate cannot be fetched
   */
  BigDecimal fetchRate(String fromCurrency, String toCurrency);
}
