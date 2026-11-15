/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.common.db;

import edu.ukma.ssdm.teamspectrum.config.AppConfig.BookingConfig;
import edu.ukma.ssdm.teamspectrum.logic.booking.InventoryRetryPredicate;
import edu.ukma.ssdm.teamspectrum.logic.booking.InventoryTransactionExecutor;
import edu.ukma.ssdm.teamspectrum.logic.booking.InventoryTransactionInvocation;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jooq.DSLContext;

/** One retry boundary for a complete inventory transaction, including all locking and time samples. */
@ApplicationScoped
public class RetryingTransactions {
  private final InventoryTransactionExecutor executor;
  private final BookingConfig config;

  @Inject
  public RetryingTransactions(InventoryTransactionExecutor executor, BookingConfig config) {
    this.executor = executor;
    this.config = config;
  }

  /** Translate temporary failures only after the separate worker's retry interceptor completes. */
  public <T> T execute(Function<DSLContext, T> operation, Supplier<T> onUnavailable) {
    var invocation =
        new InventoryTransactionInvocation<>(
            operation, System.nanoTime() + config.retryBudget().value().toNanos());
    try {
      return executor.execute(invocation);
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      return onUnavailable.get();
    } catch (RuntimeException failure) {
      if (InventoryRetryPredicate.interrupted(failure)) {
        Thread.currentThread().interrupt();
        return onUnavailable.get();
      }
      if (InventoryRetryPredicate.deadlineExceeded(failure)
          || new InventoryRetryPredicate().test(failure)) {
        return onUnavailable.get();
      }
      throw failure;
    }
  }
}
