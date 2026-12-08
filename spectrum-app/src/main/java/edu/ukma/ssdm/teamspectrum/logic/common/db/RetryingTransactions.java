/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.common.db;

import edu.ukma.ssdm.teamspectrum.config.TransactionRetryConfig;
import edu.ukma.ssdm.teamspectrum.logic.booking.InventoryRetryPredicate;
import edu.ukma.ssdm.teamspectrum.logic.booking.InventoryTransactionExecutor;
import edu.ukma.ssdm.teamspectrum.logic.booking.InventoryTransactionInvocation;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jooq.DSLContext;

/** Retries complete transactions under a single monotonic deadline. */
public class RetryingTransactions {
  private final InventoryTransactionExecutor executor;
  private final TransactionRetryConfig config;
  private final InventoryRetryPredicate retryable = new InventoryRetryPredicate();

  public RetryingTransactions(
      InventoryTransactionExecutor executor, TransactionRetryConfig config) {
    this.executor = executor;
    this.config = config;
  }

  public <T> T execute(Function<DSLContext, T> operation, Supplier<T> onUnavailable) {
    try {
      return execute(operation);
    } catch (RuntimeException failure) {
      if (retryable.test(failure)
          || InventoryRetryPredicate.deadlineExceeded(failure)
          || InventoryRetryPredicate.interrupted(failure)) {
        return onUnavailable.get();
      }
      throw failure;
    }
  }

  public <T> T execute(Function<DSLContext, T> operation) {
    long deadline = System.nanoTime() + config.retryBudget().value().toNanos();
    var invocation = new InventoryTransactionInvocation<>(operation, deadline);
    var policy = config.retry();
    long delay = policy.delay().value().toMillis();
    long maxDelay = policy.maxDelay().value().toMillis();
    long jitter = TimeUnit.MILLISECONDS.toNanos(policy.jitter().value().toMillis());
    for (int retries = 0; ; retries++) {
      try {
        return executor.execute(invocation, config.lockTimeout());
      } catch (RuntimeException failure) {
        if (InventoryRetryPredicate.interrupted(failure)) {
          Thread.currentThread().interrupt();
        }
        if (!retryable.test(failure) || retries == policy.maxRetries()) {
          throw failure;
        }
        waitForRetry(deadline, delay, jitter, failure);
        int factor = policy.backoffFactor();
        delay = delay > maxDelay / factor ? maxDelay : delay * factor;
      }
    }
  }

  @SuppressFBWarnings(
      value = "PREDICTABLE_RANDOM",
      justification = "Randomness is used only to spread transaction retries over time.")
  private static void waitForRetry(
      long deadline, long delay, long jitter, RuntimeException failure) {
    long remaining = deadline - System.nanoTime();
    if (remaining <= 0) {
      throw failure;
    }
    long base = TimeUnit.MILLISECONDS.toNanos(delay);
    long offset = jitter == 0 ? 0 : ThreadLocalRandom.current().nextLong(-jitter, jitter);
    long wait = base + Math.clamp(offset, -base, remaining - base);
    try {
      TimeUnit.NANOSECONDS.sleep(wait);
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(
          "Interrupted while waiting to retry a transaction", interrupted);
    }
    if (deadline - System.nanoTime() <= 0) {
      throw failure;
    }
  }
}
