/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.jooq.DSLContext;

/** One immutable operation and monotonic deadline, reused by every attempt. */
public record InventoryTransactionInvocation<T>(Function<DSLContext, T> operation, long deadline) {
  public InventoryTransactionInvocation {
    Objects.requireNonNull(operation, "Inventory operation must not be null");
  }

  long remainingMillis() {
    if (Thread.currentThread().isInterrupted()) {
      throw new InventoryDeadlineExceededException();
    }
    long remaining = deadline - System.nanoTime();
    if (remaining <= 0) throw new InventoryDeadlineExceededException();
    return Math.max(1, TimeUnit.NANOSECONDS.toMillis(remaining));
  }
}
