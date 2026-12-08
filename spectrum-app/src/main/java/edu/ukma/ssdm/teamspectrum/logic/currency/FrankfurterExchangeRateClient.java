/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.currency;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.eclipse.microprofile.rest.client.inject.RestClient;

@ApplicationScoped
public class FrankfurterExchangeRateClient implements ExchangeRateClient {
  private final FrankfurterRestClient client;

  @Inject
  public FrankfurterExchangeRateClient(@RestClient FrankfurterRestClient client) {
    this.client = client;
  }

  @Override
  public BigDecimal fetchRate(Currency fromCurrency, Currency toCurrency) {
    String base = fromCurrency.getCurrencyCode();
    String quote = toCurrency.getCurrencyCode();
    if (base.equals(quote)) {
      return BigDecimal.ONE;
    }

    String pair = base + "/" + quote;
    Rate response = fetch(() -> client.getRate(base, quote), pair);
    return readRate(response, fromCurrency, toCurrency);
  }

  @Override
  public Map<Currency, BigDecimal> fetchRates(Currency fromCurrency, Set<Currency> toCurrencies) {
    Set<Currency> quotes =
        toCurrencies.stream()
            .filter(target -> !fromCurrency.equals(target))
            .collect(Collectors.toUnmodifiableSet());
    boolean includeIdentityRate = toCurrencies.contains(fromCurrency);
    if (quotes.isEmpty()) {
      return includeIdentityRate ? Map.of(fromCurrency, BigDecimal.ONE) : Map.of();
    }

    Map<Currency, BigDecimal> rates = fetchQuotedRates(fromCurrency, quotes);
    if (includeIdentityRate) {
      rates.put(fromCurrency, BigDecimal.ONE);
    }
    return Map.copyOf(rates);
  }

  private Map<Currency, BigDecimal> fetchQuotedRates(Currency fromCurrency, Set<Currency> quotes) {
    String base = fromCurrency.getCurrencyCode();
    Set<String> quoteCodes =
        quotes.stream()
            .map(Currency::getCurrencyCode)
            .collect(Collectors.toCollection(TreeSet::new));
    String description = base + "/[" + String.join(",", quoteCodes) + "]";
    List<Rate> responses = fetch(() -> client.getRates(base, quoteCodes), description);
    if (responses == null) {
      throw new ExchangeRateException(
          "Frankfurter returned an invalid rate list for " + description);
    }
    Map<Currency, BigDecimal> rates =
        responses.stream()
            .map(row -> readQuote(row, fromCurrency, quotes))
            .collect(
                Collectors.toMap(
                    Map.Entry::getKey,
                    Map.Entry::getValue,
                    (first, duplicate) -> {
                      throw new ExchangeRateException(
                          "Frankfurter returned a duplicate quote for " + description);
                    },
                    HashMap::new));
    requireAllQuotes(base, quotes, rates);
    return rates;
  }

  private static void requireAllQuotes(
      String base, Set<Currency> quotes, Map<Currency, BigDecimal> rates) {
    if (rates.size() == quotes.size()) {
      return;
    }
    String missingQuotes =
        quotes.stream()
            .filter(quote -> !rates.containsKey(quote))
            .map(Currency::getCurrencyCode)
            .sorted()
            .collect(Collectors.joining(","));
    throw new ExchangeRateException("Frankfurter omitted rates for " + base + "/" + missingQuotes);
  }

  private static Map.Entry<Currency, BigDecimal> readQuote(
      Rate row, Currency base, Set<Currency> requestedQuotes) {
    Currency quote = row == null ? null : row.to();
    if (quote == null || !requestedQuotes.contains(quote)) {
      throw new ExchangeRateException(
          "Frankfurter returned an unexpected quote for " + base + "/" + quote);
    }
    return Map.entry(quote, readRate(row, base, quote));
  }

  private static <T> T fetch(Supplier<T> request, String description) {
    try {
      return request.get();
    } catch (WebApplicationException failure) {
      throw new ExchangeRateException(
          "Frankfurter returned HTTP " + failure.getResponse().getStatus() + " for " + description,
          failure);
    } catch (ProcessingException failure) {
      throw new ExchangeRateException(
          "Could not read Frankfurter rate for " + description, failure);
    }
  }

  private static BigDecimal readRate(Rate row, Currency base, Currency quote) {
    if (row == null
        || !base.equals(row.from())
        || !quote.equals(row.to())
        || row.rate() == null
        || row.rate().signum() <= 0) {
      throw new ExchangeRateException(
          "Frankfurter returned an invalid rate for " + base + "/" + quote);
    }
    return row.rate();
  }
}
