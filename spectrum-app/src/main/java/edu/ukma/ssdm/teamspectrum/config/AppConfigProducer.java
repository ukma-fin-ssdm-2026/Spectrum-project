/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.config;

import edu.ukma.ssdm.teamspectrum.config.AppConfig.BookingConfig;
import edu.ukma.ssdm.teamspectrum.config.AppConfig.DbConfig;
import edu.ukma.ssdm.teamspectrum.config.AppConfig.JwtConfig;
import edu.ukma.ssdm.teamspectrum.config.AppConfig.RetryConfig;
import edu.ukma.ssdm.teamspectrum.config.AppConfig.RoomConfig;
import edu.ukma.ssdm.teamspectrum.logic.booking.InventoryTransactionExecutor;
import edu.ukma.ssdm.teamspectrum.logic.common.NonNegativeDuration;
import edu.ukma.ssdm.teamspectrum.logic.common.PositiveDuration;
import edu.ukma.ssdm.teamspectrum.logic.common.db.RetryingTransactions;
import io.quarkus.runtime.StartupEvent;
import io.smallrye.common.annotation.Identifier;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import java.time.Duration;
import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.inject.ConfigProperty;

@ApplicationScoped
public class AppConfigProducer {
  void initialize(@Observes StartupEvent event, AppConfig config) {
    // Injecting the singleton creates and validates AppConfig before startup completes.
  }

  @Produces
  @Singleton
  AppConfig appConfig(
      @ConfigProperty(name = "app.jwt.secret") String secret,
      @ConfigProperty(name = "app.jwt.issuer") String issuer,
      @ConfigProperty(name = "app.jwt.token-lifetime") Duration tokenLifetime,
      @ConfigProperty(name = "app.db.query-timeout-seconds") int queryTimeoutSeconds,
      @ConfigProperty(name = "app.db.transaction-timeout") Duration transactionTimeout,
      @ConfigProperty(name = "app.db.retry.max-retries") int maxRetries,
      @ConfigProperty(name = "app.db.retry.delay-millis") long delayMillis,
      @ConfigProperty(name = "app.db.retry.jitter-millis") long jitterMillis,
      @ConfigProperty(name = "app.db.retry.backoff-factor") int backoffFactor,
      @ConfigProperty(name = "app.db.retry.max-delay-millis") long maxDelayMillis,
      @ConfigProperty(name = "app.booking.lock-timeout", defaultValue = "PT1S")
          Duration bookingLockTimeout,
      @ConfigProperty(name = "app.booking.retry-budget", defaultValue = "PT10S")
          Duration bookingRetryBudget,
      @ConfigProperty(name = "app.room.lock-timeout", defaultValue = "PT1S")
          Duration roomLockTimeout,
      @ConfigProperty(name = "app.room.retry-budget", defaultValue = "PT10S")
          Duration roomRetryBudget,
      @ConfigProperty(name = "quarkus.scheduler.enabled", defaultValue = "true")
          boolean expirationEnabled,
      Config config) {
    var retry =
        new RetryConfig(
            maxRetries,
            new NonNegativeDuration(Duration.ofMillis(delayMillis)),
            new NonNegativeDuration(Duration.ofMillis(jitterMillis)),
            backoffFactor,
            new NonNegativeDuration(Duration.ofMillis(maxDelayMillis)));
    return new AppConfig(
        new JwtConfig(secret, issuer, new PositiveDuration(tokenLifetime)),
        new DbConfig(
            new PositiveDuration(Duration.ofSeconds(queryTimeoutSeconds)),
            new PositiveDuration(transactionTimeout),
            retry),
        new BookingConfig(
            new PositiveDuration(bookingLockTimeout),
            new PositiveDuration(bookingRetryBudget),
            expirationEnabled,
            transactionRetry(config, "app.booking.retry.", retry)),
        new RoomConfig(
            new PositiveDuration(roomLockTimeout),
            new PositiveDuration(roomRetryBudget),
            transactionRetry(config, "app.room.retry.", retry)));
  }

  private static RetryConfig transactionRetry(Config config, String prefix, RetryConfig defaults) {
    return new RetryConfig(
        config
            .getOptionalValue(prefix + "max-retries", Integer.class)
            .orElse(defaults.maxRetries()),
        retryDuration(config, prefix + "delay-millis", defaults.delay()),
        retryDuration(config, prefix + "jitter-millis", defaults.jitter()),
        config
            .getOptionalValue(prefix + "backoff-factor", Integer.class)
            .orElse(defaults.backoffFactor()),
        retryDuration(config, prefix + "max-delay-millis", defaults.maxDelay()));
  }

  private static NonNegativeDuration retryDuration(
      Config config, String property, NonNegativeDuration fallback) {
    return config
        .getOptionalValue(property, Long.class)
        .map(Duration::ofMillis)
        .map(NonNegativeDuration::new)
        .orElse(fallback);
  }

  @Produces
  @Singleton
  JwtConfig jwtConfig(AppConfig config) {
    return config.jwt();
  }

  @Produces
  @Singleton
  DbConfig dbConfig(AppConfig config) {
    return config.db();
  }

  @Produces
  @Singleton
  RetryConfig retryConfig(AppConfig config) {
    return config.db().retry();
  }

  @Produces
  @Singleton
  BookingConfig bookingConfig(AppConfig config) {
    return config.booking();
  }

  @Produces
  @Singleton
  RoomConfig roomConfig(AppConfig config) {
    return config.room();
  }

  @Produces
  @Singleton
  RetryingTransactions bookingTransactions(
      InventoryTransactionExecutor executor, BookingConfig config) {
    return new RetryingTransactions(executor, config);
  }

  @Produces
  @Singleton
  @Identifier("roomTransactions")
  RetryingTransactions roomTransactions(InventoryTransactionExecutor executor, RoomConfig config) {
    return new RetryingTransactions(executor, config);
  }
}
