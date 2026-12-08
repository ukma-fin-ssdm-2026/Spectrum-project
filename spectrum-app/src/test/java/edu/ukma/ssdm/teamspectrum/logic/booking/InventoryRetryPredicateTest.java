/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import org.jooq.exception.DataAccessException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class InventoryRetryPredicateTest {
  private final InventoryRetryPredicate predicate = new InventoryRetryPredicate();

  @Test
  void handlesMissingSqlStatesAndNonDatabaseFailures() {
    assertFalse(predicate.test(new DataAccessException("query", new SQLException())));
    assertFalse(predicate.test(new IllegalArgumentException("bug")));
    assertFalse(predicate.test(null));
    assertTrue(predicate.test(new DataAccessException("query", new SQLTimeoutException())));
  }

  @Test
  void deadlineAndInterruptionSignalsAreNeverRetried() {
    assertFalse(predicate.test(new InventoryDeadlineExceededException()));
    assertFalse(predicate.test(new DataAccessException("query", new InterruptedException())));
    assertTrue(
        InventoryRetryPredicate.deadlineExceeded(
            new IllegalStateException(new InventoryDeadlineExceededException())));
  }

  @Test
  void traversesCyclicCauseChainsWithoutLooping() {
    var first = new IllegalStateException("outer");
    var second = new SQLException("inner", "40001");
    first.initCause(second);
    second.initCause(first);
    assertTrue(predicate.test(first));
    assertFalse(InventoryRetryPredicate.interrupted(first));
    assertFalse(InventoryRetryPredicate.deadlineExceeded(first));
  }
}
