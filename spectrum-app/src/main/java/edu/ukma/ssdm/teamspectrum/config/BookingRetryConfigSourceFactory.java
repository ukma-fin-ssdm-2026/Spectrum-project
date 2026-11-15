/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.config;

import io.quarkus.runtime.configuration.DurationConverter;
import io.smallrye.config.ConfigSourceContext;
import io.smallrye.config.ConfigSourceFactory;
import io.smallrye.config.PropertiesConfigSource;
import java.util.List;
import java.util.Map;
import org.eclipse.microprofile.config.spi.ConfigSource;

/** Adapt the existing duration setting to the numeric milliseconds required by @Retry. */
public final class BookingRetryConfigSourceFactory implements ConfigSourceFactory {
  static final String RETRY_BUDGET_MILLIS = "app.internal.booking.retry-budget-millis";
  static final String RETRY_DELAY_MILLIS = "app.internal.booking.retry-delay-millis";
  static final String RETRY_MAX_DELAY_MILLIS = "app.internal.booking.retry-max-delay-millis";

  @Override
  public Iterable<ConfigSource> getConfigSources(ConfigSourceContext context) {
    var configured = context.getValue("app.booking.retry-budget");
    String value =
        configured == null || configured.getValue() == null ? "PT10S" : configured.getValue();
    long millis = new DurationConverter().convert(value).toMillis();
    if (millis < 1) {
      throw new IllegalArgumentException("Inventory retry budget must be at least one millisecond");
    }
    // SmallRye validates both initial delay and maximum backoff strictly below maxDuration.
    long maxAllowedDelay = millis - 1;
    long delay =
        Math.min(configuredMillis(context, "app.db.retry.delay-millis", 200L), maxAllowedDelay);
    long maxDelay =
        Math.min(
            configuredMillis(context, "app.db.retry.max-delay-millis", 1000L), maxAllowedDelay);
    return List.of(
        new PropertiesConfigSource(
            Map.of(
                RETRY_BUDGET_MILLIS, Long.toString(millis),
                RETRY_DELAY_MILLIS, Long.toString(delay),
                RETRY_MAX_DELAY_MILLIS, Long.toString(maxDelay)),
            "booking retry duration adapter"));
  }

  private static long configuredMillis(
      ConfigSourceContext context, String name, long defaultValue) {
    var configured = context.getValue(name);
    return configured == null || configured.getValue() == null
        ? defaultValue
        : Long.parseLong(configured.getValue());
  }
}
