/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.reliability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import edu.ukma.ssdm.teamspectrum.config.AppConfig.BookingConfig;
import edu.ukma.ssdm.teamspectrum.logic.booking.InventoryTransactionExecutor;
import edu.ukma.ssdm.teamspectrum.logic.booking.InventoryTransactionInvocation;
import edu.ukma.ssdm.teamspectrum.logic.common.db.RetryingTransactions;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.jooq.DSLContext;
import org.jooq.Isolation;
import org.jooq.TransactionalCallable;
import org.jooq.exception.DataAccessException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestProfile(InventoryTransactionDeadlineTest.Profile.class)
@Tag("reliability")
class InventoryTransactionDeadlineTest {
  @Inject RetryingTransactions transactions;
  @Inject InventoryTransactionExecutor executor;
  @Inject BookingConfig bookingConfig;
  @InjectMock DSLContext dsl;

  public static class Profile extends BaseTestProfile {
    @Override
    public Map<String, String> getConfigOverrides() {
      var overrides = new HashMap<>(super.getConfigOverrides());
      overrides.putAll(
          Map.of(
              "app.booking.retry-budget", "PT0.25S",
              "app.db.retry.max-retries", "10",
              "app.db.retry.delay-millis", "100",
              "app.db.retry.jitter-millis", "0",
              "app.db.retry.max-delay-millis", "200"));
      return overrides;
    }
  }

  @Test
  void refusesToStartSqlForAnExpiredInvocation() {
    var invocation = new InventoryTransactionInvocation<>(tx -> "unused", System.nanoTime() - 1);
    var failure =
        assertThrows(
            RuntimeException.class,
            () -> executor.execute(invocation, bookingConfig.lockTimeout()));
    assertEquals("InventoryDeadlineExceededException", failure.getClass().getSimpleName());
    verifyNoInteractions(dsl);
  }

  @Test
  void capsBackoffAtTheDeadlineAndNeverStartsAnotherTransaction() {
    when(dsl.transactionResult(
            org.mockito.ArgumentMatchers.<TransactionalCallable<String>>any(),
            eq(Isolation.REPEATABLE_READ)))
        .thenAnswer(
            call -> {
              // Simulate transaction work using most of the budget before its retryable failure.
              Thread.sleep(200);
              throw contention();
            });
    long started = System.nanoTime();
    assertEquals("busy", transactions.execute(tx -> "success", () -> "busy"));
    long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    assertTrue(elapsedMillis >= 250, "Backoff should use the remaining retry budget");
    assertTrue(elapsedMillis < 250 + 2000, "Unexpected delay: " + elapsedMillis);
    verify(dsl)
        .transactionResult(
            org.mockito.ArgumentMatchers.<TransactionalCallable<String>>any(),
            eq(Isolation.REPEATABLE_READ));
  }

  @Test
  void translatesAnInterruptionDuringBackoffAndPreservesTheFlag() throws Exception {
    var attempted = new CountDownLatch(1);
    when(dsl.transactionResult(
            org.mockito.ArgumentMatchers.<TransactionalCallable<String>>any(),
            eq(Isolation.REPEATABLE_READ)))
        .thenAnswer(
            call -> {
              attempted.countDown();
              throw contention();
            });
    var result = new AtomicReference<String>();
    var interrupted = new AtomicBoolean();
    var failure = new AtomicReference<Throwable>();
    var caller =
        new Thread(
            () -> {
              try {
                result.set(transactions.execute(tx -> "success", () -> "busy"));
                interrupted.set(Thread.currentThread().isInterrupted());
              } catch (Throwable caught) {
                failure.set(caught);
              }
            });
    caller.start();
    try {
      assertTrue(attempted.await(2, TimeUnit.SECONDS));
      Thread.sleep(20);
      caller.interrupt();
      caller.join(2000);
      assertFalse(caller.isAlive());
      assertEquals(null, failure.get());
      assertEquals("busy", result.get());
      assertTrue(interrupted.get());
      verify(dsl)
          .transactionResult(
              org.mockito.ArgumentMatchers.<TransactionalCallable<String>>any(),
              eq(Isolation.REPEATABLE_READ));
    } finally {
      caller.interrupt();
      caller.join(2000);
    }
  }

  private static DataAccessException contention() {
    return new DataAccessException(
        "inventory contention", new SQLException("lock timeout", "55P03"));
  }
}
