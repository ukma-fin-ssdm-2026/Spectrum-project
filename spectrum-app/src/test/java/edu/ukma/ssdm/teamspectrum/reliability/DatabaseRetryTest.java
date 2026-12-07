/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.reliability;

import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Rooms.ROOMS;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Users.USERS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import edu.ukma.ssdm.teamspectrum.config.AppConfig;
import edu.ukma.ssdm.teamspectrum.config.AppConfig.DbConfig;
import edu.ukma.ssdm.teamspectrum.config.AppConfig.JwtConfig;
import edu.ukma.ssdm.teamspectrum.config.AppConfig.RetryConfig;
import edu.ukma.ssdm.teamspectrum.logic.auth.UserRepository;
import edu.ukma.ssdm.teamspectrum.logic.hotel.HotelRepository;
import edu.ukma.ssdm.teamspectrum.logic.room.RoomPage;
import edu.ukma.ssdm.teamspectrum.logic.room.RoomSearchCriteria;
import edu.ukma.ssdm.teamspectrum.logic.room.RoomService;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.Isolation;
import org.jooq.TransactionalCallable;
import org.jooq.exception.DataAccessException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestProfile(DatabaseRetryTest.Profile.class)
@Tag("reliability")
class DatabaseRetryTest {
  @Inject AppConfig config;
  @Inject JwtConfig jwtConfig;
  @Inject DbConfig dbConfig;
  @Inject RetryConfig retryConfig;
  @InjectMock DSLContext dsl;
  @Inject UserRepository users;
  @Inject HotelRepository hotels;
  @Inject RoomService rooms;

  public static class Profile extends BaseTestProfile {
    @Override
    public Map<String, String> getConfigOverrides() {
      var base = new HashMap<>(super.getConfigOverrides());
      base.putAll(
          Map.of(
              "app.db.retry.max-retries",
              "2",
              "app.db.query-timeout-seconds",
              "7",
              "app.db.transaction-timeout",
              "PT12S"));
      return base;
    }
  }

  @Test
  void retriesWrappedTimeoutsUpToConfiguredLimitThenPropagatesOriginalFailure() {
    var failure = new DataAccessException("query", new SQLTimeoutException());
    when(dsl.selectFrom(USERS)).thenThrow(failure);

    assertSame(failure, assertThrows(DataAccessException.class, () -> users.findByEmail("a@b.c")));
    verify(dsl, times(3)).selectFrom(USERS);
  }

  @Test
  void retriesPostgresStatementTimeoutsInHotelRepository() {
    var failure = new DataAccessException("query", new SQLException("statement timeout", "57014"));
    when(dsl.selectDistinct(ROOMS.CURRENCY)).thenThrow(failure);

    assertSame(
        failure, assertThrows(DataAccessException.class, () -> hotels.findById(UUID.randomUUID())));
    verify(dsl, times(3)).selectDistinct(ROOMS.CURRENCY);
  }

  @Test
  void retriesPostgresTransactionTimeoutsInRoomService() {
    var failure =
        new DataAccessException("query", new SQLException("transaction timeout", "25P04"));
    when(dsl.transactionResult(
            org.mockito.ArgumentMatchers.<TransactionalCallable<?>>any(),
            eq(Isolation.REPEATABLE_READ)))
        .thenThrow(failure);

    assertSame(
        failure,
        assertThrows(
            DataAccessException.class, () -> rooms.findById(UUID.randomUUID(), UUID.randomUUID())));
    verify(dsl, times(3))
        .transactionResult(
            org.mockito.ArgumentMatchers.<TransactionalCallable<?>>any(),
            eq(Isolation.REPEATABLE_READ));
  }

  @Test
  void exposesTheSameNestedConfigurationInstancesWithOverriddenSettings() {
    assertSame(config.jwt(), jwtConfig);
    assertSame(config.db(), dbConfig);
    assertSame(dbConfig.retry(), retryConfig);
    assertEquals(2, retryConfig.maxRetries());
    assertEquals(7, dbConfig.queryTimeoutSeconds());
    assertEquals(java.time.Duration.ofSeconds(12), dbConfig.transactionTimeout().value());
  }

  @Test
  void restartsWholeTransactionAndReturnsResultWhenRetrySucceeds() {
    var failure = new DataAccessException("query", new SQLTimeoutException());
    var expected = new RoomPage(List.of(), 0);
    when(dsl.transactionResult(
            org.mockito.ArgumentMatchers.<TransactionalCallable<RoomPage>>any(),
            eq(Isolation.REPEATABLE_READ)))
        .thenThrow(failure)
        .thenReturn(expected);

    assertSame(
        expected,
        rooms.findPage(
            UUID.randomUUID(),
            new RoomSearchCriteria(null, null, null, null, null, null, null, null, null, 0, 10)));
    verify(dsl, times(2))
        .transactionResult(
            org.mockito.ArgumentMatchers.<TransactionalCallable<RoomPage>>any(),
            eq(Isolation.REPEATABLE_READ));
  }

  @Test
  void doesNotRetryConstraintViolations() {
    var failure = new DataAccessException("query", new SQLException("duplicate key", "23505"));
    when(dsl.selectFrom(USERS)).thenThrow(failure);

    assertSame(failure, assertThrows(DataAccessException.class, () -> users.findByEmail("a@b.c")));
    verify(dsl).selectFrom(USERS);
  }
}
