/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

import edu.ukma.ssdm.teamspectrum.config.AppConfig.BookingConfig;
import edu.ukma.ssdm.teamspectrum.config.AppConfig.DbConfig;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.smallrye.faulttolerance.api.ExponentialBackoff;
import io.smallrye.faulttolerance.api.RetryWhen;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.faulttolerance.Retry;
import org.jooq.DSLContext;
import org.jooq.Isolation;
import org.jooq.impl.DSL;

/** CDI retry boundary: each invocation makes exactly one complete transaction attempt. */
@ApplicationScoped
public class InventoryTransactionExecutor {
  private final DSLContext dsl;
  private final DbConfig dbConfig;
  private final BookingConfig bookingConfig;

  @Inject
  @SuppressFBWarnings(
      value = "EI_EXPOSE_REP2",
      justification = "CDI injects shared infrastructure and immutable application configuration")
  public InventoryTransactionExecutor(
      DSLContext dsl, DbConfig dbConfig, BookingConfig bookingConfig) {
    this.dsl = dsl;
    this.dbConfig = dbConfig;
    this.bookingConfig = bookingConfig;
  }

  @Retry
  @ExponentialBackoff
  @RetryWhen(exception = InventoryRetryPredicate.class)
  public <T> T execute(InventoryTransactionInvocation<T> invocation) throws InterruptedException {
    // SmallRye 6.11 checks maxDuration before and after backoff, but does not clamp the sleep.
    // The explicit deadline prevents a new SQL attempt after the inventory budget expires.
    invocation.remainingMillis();
    return dsl.transactionResult(
        configuration -> {
          DSLContext tx = DSL.using(configuration);
          tx.setLocal(
                  "transaction_timeout",
                  DSL.inline(
                      Math.clamp(
                          dbConfig.transactionTimeout().value().toMillis(),
                          1L,
                          invocation.remainingMillis())))
              .execute();
          tx.setLocal(
                  "lock_timeout",
                  DSL.inline(
                      Math.min(
                          invocation.remainingMillis(),
                          bookingConfig.lockTimeout().value().toMillis())))
              .execute();
          tx.setLocal(
                  "statement_timeout",
                  DSL.inline(
                      Math.min(
                          invocation.remainingMillis(),
                          dbConfig.queryTimeout().value().toMillis())))
              .execute();
          invocation.remainingMillis();
          return invocation.operation().apply(tx);
        },
        Isolation.REPEATABLE_READ);
  }
}
