/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.Predicate;

/** Inventory retries restart the whole transaction after contention or database timeouts. */
public final class InventoryRetryPredicate implements Predicate<Throwable> {
  private static final Set<String> RETRYABLE_STATES =
      Set.of("40001", "40P01", "55P03", "57014", "25P04");

  @Override
  public boolean test(Throwable failure) {
    if (interrupted(failure)) return false;
    Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    boolean retryable = false;
    for (Throwable cause = failure; cause != null && visited.add(cause); cause = cause.getCause()) {
      if (cause instanceof InventoryDeadlineExceededException) return false;
      if (cause instanceof SQLTimeoutException
          || (cause instanceof SQLException sql
              && sql.getSQLState() != null
              && RETRYABLE_STATES.contains(sql.getSQLState()))) {
        retryable = true;
      }
    }
    return retryable;
  }

  public static boolean interrupted(Throwable failure) {
    Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    for (Throwable cause = failure; cause != null && visited.add(cause); cause = cause.getCause()) {
      if (cause instanceof InterruptedException) return true;
    }
    return false;
  }

  public static boolean deadlineExceeded(Throwable failure) {
    Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    for (Throwable cause = failure; cause != null && visited.add(cause); cause = cause.getCause()) {
      if (cause instanceof InventoryDeadlineExceededException) return true;
    }
    return false;
  }
}
