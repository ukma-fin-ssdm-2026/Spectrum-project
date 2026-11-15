/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.config;

import edu.ukma.ssdm.teamspectrum.config.AppConfig.BookingConfig;
import edu.ukma.ssdm.teamspectrum.config.AppConfig.DbConfig;
import edu.ukma.ssdm.teamspectrum.config.AppConfig.JwtConfig;
import edu.ukma.ssdm.teamspectrum.config.AppConfig.RetryConfig;
import edu.ukma.ssdm.teamspectrum.logic.common.NonNegativeDuration;
import edu.ukma.ssdm.teamspectrum.logic.common.PositiveDuration;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import java.time.Duration;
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
          Duration lockTimeout,
      @ConfigProperty(name = "app.booking.retry-budget", defaultValue = "PT10S")
          Duration retryBudget,
      @ConfigProperty(name = "app.booking.expiration-batch-size", defaultValue = "100")
          int batchSize,
      @ConfigProperty(name = "quarkus.scheduler.enabled", defaultValue = "true")
          boolean expirationEnabled) {
    return new AppConfig(
        new JwtConfig(secret, issuer, new PositiveDuration(tokenLifetime)),
        new DbConfig(
            new PositiveDuration(Duration.ofSeconds(queryTimeoutSeconds)),
            new PositiveDuration(transactionTimeout),
            new RetryConfig(
                maxRetries,
                new NonNegativeDuration(Duration.ofMillis(delayMillis)),
                new NonNegativeDuration(Duration.ofMillis(jitterMillis)),
                backoffFactor,
                new NonNegativeDuration(Duration.ofMillis(maxDelayMillis)))),
        new BookingConfig(
            new PositiveDuration(lockTimeout),
            new PositiveDuration(retryBudget),
            batchSize,
            expirationEnabled));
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
}
