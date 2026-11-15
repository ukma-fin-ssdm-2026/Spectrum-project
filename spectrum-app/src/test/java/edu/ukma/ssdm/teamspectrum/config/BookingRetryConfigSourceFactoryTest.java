/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.smallrye.config.ConfigSourceContext;
import io.smallrye.config.ConfigValue;
import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@Tag("unit")
class BookingRetryConfigSourceFactoryTest {
  @Test
  void derivesTheDefaultWithoutDependingOnCdiStartup() {
    var config =
        new SmallRyeConfigBuilder().withSources(new BookingRetryConfigSourceFactory()).build();
    assertEquals(
        10_000L, config.getValue(BookingRetryConfigSourceFactory.RETRY_BUDGET_MILLIS, Long.class));
    assertEquals(
        200L, config.getValue(BookingRetryConfigSourceFactory.RETRY_DELAY_MILLIS, Long.class));
    assertEquals(
        1000L, config.getValue(BookingRetryConfigSourceFactory.RETRY_MAX_DELAY_MILLIS, Long.class));
  }

  @ParameterizedTest
  @CsvSource({
    "PT10S,200,1000,200,1000",
    "PT1S,200,1000,200,999",
    "10ms,200,1000,9,9",
    "1ms,200,1000,0,0",
    "PT1S,1,4,1,4"
  })
  void keepsBothWorkerDelaysStrictlyBelowTheBudget(
      String budget, long delay, long maxDelay, long expectedDelay, long expectedMaxDelay) {
    var config =
        new SmallRyeConfigBuilder()
            .withSources(
                new PropertiesConfigSource(
                    Map.of(
                        "app.booking.retry-budget",
                        budget,
                        "app.db.retry.delay-millis",
                        Long.toString(delay),
                        "app.db.retry.max-delay-millis",
                        Long.toString(maxDelay)),
                    "test"))
            .withSources(new BookingRetryConfigSourceFactory())
            .build();
    assertEquals(
        expectedDelay,
        config.getValue(BookingRetryConfigSourceFactory.RETRY_DELAY_MILLIS, Long.class));
    assertEquals(
        expectedMaxDelay,
        config.getValue(BookingRetryConfigSourceFactory.RETRY_MAX_DELAY_MILLIS, Long.class));
  }

  @ParameterizedTest
  @ValueSource(strings = {"PT0S", "-1ms", "PT0.0005S"})
  void rejectsBudgetsThatWouldDisableTheRetryDurationLimit(String budget) {
    var context = mock(ConfigSourceContext.class);
    when(context.getValue("app.booking.retry-budget"))
        .thenReturn(
            ConfigValue.builder().withName("app.booking.retry-budget").withValue(budget).build());
    assertThrows(
        IllegalArgumentException.class,
        () -> new BookingRetryConfigSourceFactory().getConfigSources(context));
  }

  @Test
  void derivesMillisecondsFromTheResolvedDurationOverride() {
    var config =
        new SmallRyeConfigBuilder()
            .withSources(
                new PropertiesConfigSource(Map.of("app.booking.retry-budget", "750ms"), "test"))
            .withSources(new BookingRetryConfigSourceFactory())
            .build();
    assertEquals(
        750L, config.getValue(BookingRetryConfigSourceFactory.RETRY_BUDGET_MILLIS, Long.class));
  }

  @Test
  void usesTheActiveProfileValue() {
    var config =
        new SmallRyeConfigBuilder()
            .withProfile("test")
            .withSources(
                new PropertiesConfigSource(
                    Map.of(
                        "app.booking.retry-budget",
                        "PT10S",
                        "%test.app.booking.retry-budget",
                        "PT0.4S"),
                    "test"))
            .withSources(new BookingRetryConfigSourceFactory())
            .build();
    assertEquals(
        400L, config.getValue(BookingRetryConfigSourceFactory.RETRY_BUDGET_MILLIS, Long.class));
  }

  @Test
  void rejectsMalformedDurationSettings() {
    var context = mock(ConfigSourceContext.class);
    when(context.getValue("app.booking.retry-budget"))
        .thenReturn(
            ConfigValue.builder()
                .withName("app.booking.retry-budget")
                .withValue("invalid")
                .build());
    assertThrows(
        IllegalArgumentException.class,
        () -> new BookingRetryConfigSourceFactory().getConfigSources(context));
  }
}
