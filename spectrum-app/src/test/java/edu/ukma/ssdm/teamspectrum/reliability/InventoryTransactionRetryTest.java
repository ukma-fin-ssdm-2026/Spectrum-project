/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.reliability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import edu.ukma.ssdm.teamspectrum.config.AppConfig;
import edu.ukma.ssdm.teamspectrum.config.AppConfig.BookingConfig;
import edu.ukma.ssdm.teamspectrum.config.AppConfig.RoomConfig;
import edu.ukma.ssdm.teamspectrum.logic.common.db.RetryingTransactions;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.smallrye.common.annotation.Identifier;
import jakarta.inject.Inject;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.jooq.DSLContext;
import org.jooq.Isolation;
import org.jooq.SQLDialect;
import org.jooq.TransactionalCallable;
import org.jooq.exception.DataAccessException;
import org.jooq.impl.DefaultConfiguration;
import org.jooq.tools.jdbc.MockConnection;
import org.jooq.tools.jdbc.MockResult;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@QuarkusTest
@TestProfile(InventoryTransactionRetryTest.Profile.class)
@Tag("reliability")
class InventoryTransactionRetryTest {
  @Inject RetryingTransactions transactions;
  @Inject AppConfig config;
  @Inject BookingConfig bookingConfig;
  @Inject RoomConfig roomConfig;

  @Inject
  @Identifier("roomTransactions")
  RetryingTransactions roomTransactions;

  @InjectMock DSLContext dsl;

  public static class Profile extends BaseTestProfile {
    @Override
    public Map<String, String> getConfigOverrides() {
      var overrides = new HashMap<>(super.getConfigOverrides());
      overrides.putAll(
          Map.of(
              "app.db.retry.max-retries", "2",
              "app.db.retry.delay-millis", "1",
              "app.db.retry.jitter-millis", "0",
              "app.db.retry.max-delay-millis", "4",
              "app.booking.retry-budget", "PT1S",
              "app.room.retry.max-retries", "0",
              "app.room.retry-budget", "PT2S"));
      return overrides;
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"40001", "40P01", "55P03", "57014", "25P04"})
  void exhaustsOnlyTheConfiguredNumberOfCompleteTransactionAttempts(String state) {
    failTransactions(new DataAccessException("inventory", new SQLException("contention", state)));
    var unavailable = new AtomicInteger();
    assertEquals(
        "busy",
        transactions.execute(
            tx -> "success",
            () -> {
              unavailable.incrementAndGet();
              return "busy";
            }));
    assertEquals(1, unavailable.get());
    verify(dsl, times(3))
        .transactionResult(
            org.mockito.ArgumentMatchers.<TransactionalCallable<String>>any(),
            eq(Isolation.REPEATABLE_READ));
  }

  @Test
  void supportsWrappedJdbcTimeoutsWithoutASqlState() {
    failTransactions(new DataAccessException("inventory", new SQLTimeoutException()));
    assertEquals("busy", transactions.execute(tx -> "success", () -> "busy"));
    verify(dsl, times(3))
        .transactionResult(
            org.mockito.ArgumentMatchers.<TransactionalCallable<String>>any(),
            eq(Isolation.REPEATABLE_READ));
  }

  @Test
  void propagatesUnexpectedFailuresAfterOneAttempt() {
    var failure = new DataAccessException("duplicate", new SQLException("duplicate key", "23505"));
    failTransactions(failure);
    assertSame(
        failure,
        assertThrows(
            DataAccessException.class, () -> transactions.execute(tx -> "success", () -> "busy")));
    verify(dsl)
        .transactionResult(
            org.mockito.ArgumentMatchers.<TransactionalCallable<String>>any(),
            eq(Isolation.REPEATABLE_READ));
  }

  @Test
  void restoresInterruptionAndDoesNotRetryIt() {
    failTransactions(new IllegalStateException(new InterruptedException("stopped")));
    try {
      assertEquals("busy", transactions.execute(tx -> "success", () -> "busy"));
      assertTrue(Thread.currentThread().isInterrupted());
      verify(dsl)
          .transactionResult(
              org.mockito.ArgumentMatchers.<TransactionalCallable<String>>any(),
              eq(Isolation.REPEATABLE_READ));
    } finally {
      Thread.interrupted();
    }
  }

  @Test
  void restartsTheOperationWithFreshTransactionContextAndCappedTimeouts() {
    var contexts = new ArrayList<DSLContext>();
    var statements = new ArrayList<String>();
    var connection =
        new MockConnection(
            context -> {
              statements.add(context.sql());
              return new MockResult[] {new MockResult(0)};
            });
    when(dsl.transactionResult(
            org.mockito.ArgumentMatchers.<TransactionalCallable<String>>any(),
            eq(Isolation.REPEATABLE_READ)))
        .thenAnswer(
            call ->
                call.<TransactionalCallable<String>>getArgument(0)
                    .run(new DefaultConfiguration().set(SQLDialect.POSTGRES).set(connection)));
    assertEquals(
        "ok",
        transactions.execute(
            tx -> {
              contexts.add(tx);
              if (contexts.size() == 1) {
                throw new DataAccessException(
                    "serialization", new SQLException("restart", "40001"));
              }
              return "ok";
            },
            () -> "busy"));
    assertEquals(2, contexts.size());
    assertTrue(contexts.get(0) != contexts.get(1));
    assertEquals(6, statements.size());
    for (String statement : statements) {
      long timeout = Long.parseLong(statement.substring(statement.lastIndexOf(' ') + 1));
      assertTrue(timeout > 0 && timeout <= 1000, statement);
    }
  }

  @Test
  void injectsTheSameValidatedBookingConfiguration() {
    assertSame(config.booking(), bookingConfig);
    assertEquals(java.time.Duration.ofSeconds(1), bookingConfig.retryBudget().value());
  }

  @Test
  void roomTransactionsUseTheirOwnRetrySettings() {
    assertSame(roomConfig, config.room());
    assertEquals(java.time.Duration.ofSeconds(2), roomConfig.retryBudget().value());
    var failure =
        new DataAccessException("room contention", new SQLException("lock timeout", "55P03"));
    failTransactions(failure);
    assertEquals("busy", roomTransactions.execute(tx -> "success", () -> "busy"));
    verify(dsl)
        .transactionResult(
            org.mockito.ArgumentMatchers.<TransactionalCallable<String>>any(),
            eq(Isolation.REPEATABLE_READ));
  }

  private void failTransactions(RuntimeException failure) {
    when(dsl.transactionResult(
            org.mockito.ArgumentMatchers.<TransactionalCallable<String>>any(),
            eq(Isolation.REPEATABLE_READ)))
        .thenThrow(failure);
  }
}
