/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.currency;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Map;
import java.util.Set;

public interface CurrencyRateService {
  Map<Currency, BigDecimal> getRates(Currency from, Set<Currency> to);
}
