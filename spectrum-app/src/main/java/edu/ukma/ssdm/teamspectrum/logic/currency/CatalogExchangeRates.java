/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.currency;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.jboss.logging.Logger;

@ApplicationScoped
public class CatalogExchangeRates {
  public static final String CURRENCY = "USD";

  private static final Currency CATALOG_CURRENCY = Currency.getInstance(CURRENCY);
  private static final Logger LOG = Logger.getLogger(CatalogExchangeRates.class);
  private static final Duration RATE_TTL = Duration.ofHours(1);
  private static final Duration RETRY_DELAY = Duration.ofMinutes(1);

  private final ExchangeRateClient client;
  private final Clock clock;
  private final Map<String, Quote> quotes = new ConcurrentHashMap<>();

  @Inject
  public CatalogExchangeRates(ExchangeRateClient client, Clock clock) {
    this.client = client;
    this.clock = clock;
  }

  public Map<String, BigDecimal> ratesFor(List<String> currencies) {
    return currencies.stream()
        .map(currency -> Map.entry(currency, quotes.compute(currency, this::currentQuote)))
        .filter(entry -> entry.getValue().rate() != null)
        .collect(
            Collectors.toMap(
                Map.Entry::getKey, entry -> entry.getValue().rate(), (previous, latest) -> latest));
  }

  private Quote currentQuote(String currency, Quote cached) {
    if (cached != null && clock.instant().isBefore(cached.expiresAt())) {
      return cached;
    }
    try {
      Currency source = Currency.getInstance(currency.strip().toUpperCase(Locale.ROOT));
      var rate = client.fetchRate(source, CATALOG_CURRENCY);
      return new Quote(rate, clock.instant().plus(RATE_TTL));
    } catch (ExchangeRateException | IllegalArgumentException failure) {
      if (Thread.currentThread().isInterrupted()) {
        throw failure;
      }
      LOG.debugf(failure, "Catalog rate unavailable for %s", currency);
      return new Quote(null, clock.instant().plus(RETRY_DELAY));
    }
  }

  private record Quote(BigDecimal rate, Instant expiresAt) {}
}
