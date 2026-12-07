/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.currency;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Currency;
import java.util.Locale;
import org.eclipse.microprofile.config.inject.ConfigProperty;

@ApplicationScoped
public class FrankfurterExchangeRateClient implements ExchangeRateClient {
  private final URI baseUri;
  private final HttpClient httpClient;
  private final ObjectReader responseReader;

  @Inject
  public FrankfurterExchangeRateClient(
      @ConfigProperty(
              name = "app.exchange-rate.frankfurter.base-url",
              defaultValue = "https://api.frankfurter.dev")
          URI baseUri,
      ObjectMapper objectMapper) {
    this.baseUri = baseUri;
    this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    this.responseReader =
        objectMapper
            .reader()
            .with(
                DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS,
                DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  }

  @Override
  public BigDecimal fetchRate(String fromCurrency, String toCurrency) {
    String base = currencyCode(fromCurrency);
    String quote = currencyCode(toCurrency);
    if (base.equals(quote)) {
      return BigDecimal.ONE;
    }

    String pair = base + "/" + quote;
    HttpRequest request =
        HttpRequest.newBuilder(baseUri.resolve("/v2/rate/" + pair))
            .timeout(Duration.ofSeconds(5))
            .header("Accept", "application/json")
            .GET()
            .build();

    try {
      HttpResponse<String> response =
          httpClient.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() != 200) {
        throw new ExchangeRateException(
            "Frankfurter returned HTTP " + response.statusCode() + " for " + pair);
      }

      JsonNode body = responseReader.readTree(response.body());
      JsonNode rate = body.path("rate");
      if (!base.equals(body.path("base").asText())
          || !quote.equals(body.path("quote").asText())
          || !rate.isNumber()
          || rate.decimalValue().signum() <= 0) {
        throw new ExchangeRateException("Frankfurter returned an invalid rate for " + pair);
      }
      return rate.decimalValue();
    } catch (IOException failure) {
      throw new ExchangeRateException("Could not read Frankfurter rate for " + pair, failure);
    } catch (InterruptedException failure) {
      Thread.currentThread().interrupt();
      throw new ExchangeRateException(
          "Interrupted while fetching Frankfurter rate for " + pair, failure);
    }
  }

  @PreDestroy
  void close() {
    httpClient.shutdownNow();
  }

  private static String currencyCode(String code) {
    if (code == null) {
      throw new IllegalArgumentException("Currency code is required");
    }
    return Currency.getInstance(code.strip().toUpperCase(Locale.ROOT)).getCurrencyCode();
  }
}
