/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

import static edu.ukma.ssdm.teamspectrum.db.jooq.Tables.BOOKINGS;
import static edu.ukma.ssdm.teamspectrum.db.jooq.Tables.HOTELS;
import static edu.ukma.ssdm.teamspectrum.db.jooq.Tables.ROOMS;
import static edu.ukma.ssdm.teamspectrum.db.jooq.Tables.USERS;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

import edu.ukma.ssdm.teamspectrum.db.jooq.enums.RoomStatus;
import edu.ukma.ssdm.teamspectrum.db.jooq.enums.RoomType;
import edu.ukma.ssdm.teamspectrum.db.jooq.enums.UserRole;
import edu.ukma.ssdm.teamspectrum.logic.common.repository.RepositoryTestProfile;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Uses PostgreSQL lock timeouts and the CDI-intercepted transaction worker. */
@QuarkusTest
@TestProfile(BookingContentionTest.Profile.class)
@Tag("integration")
class BookingContentionTest {
  private static final Duration RETRY_BUDGET = Duration.ofMillis(250);
  private static final Duration MAX_BACKOFF = Duration.ofMillis(40);
  private static final Duration SCHEDULING_ALLOWANCE = Duration.ofMillis(500);

  @Inject DSLContext dsl;
  @Inject BookingService bookings;
  @Inject DataSource dataSource;
  @InjectMock Clock clock;
  private UUID hotelId;
  private UUID roomId;
  private UUID clientId;

  public static class Profile extends RepositoryTestProfile {
    @Override
    public Map<String, String> getConfigOverrides() {
      var config = new HashMap<>(super.getConfigOverrides());
      config.put("quarkus.scheduler.enabled", "false");
      config.put("app.booking.retry-budget", "PT0.25S");
      config.put("app.booking.lock-timeout", "PT0.04S");
      config.put("app.db.retry.max-retries", "10");
      config.put("app.db.retry.delay-millis", "10");
      config.put("app.db.retry.jitter-millis", "0");
      config.put("app.db.retry.max-delay-millis", "40");
      return config;
    }
  }

  @BeforeEach
  void seed() {
    when(clock.instant()).thenReturn(Instant.parse("2030-06-01T09:00:00Z"));
    when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    hotelId = UUID.randomUUID();
    roomId = UUID.randomUUID();
    clientId = UUID.randomUUID();
    dsl.insertInto(USERS)
        .set(USERS.ID, clientId)
        .set(USERS.EMAIL, clientId + "@booking-contention.test")
        .set(USERS.PASSWORD_HASH, "unused")
        .set(USERS.ROLE, UserRole.CLIENT)
        .execute();
    dsl.insertInto(HOTELS)
        .set(HOTELS.ID, hotelId)
        .set(HOTELS.NAME, hotelId.toString())
        .set(HOTELS.PRICE_PER_NIGHT, BigDecimal.TEN)
        .set(HOTELS.RATING, 4.0)
        .execute();
    dsl.insertInto(ROOMS)
        .set(ROOMS.ID, roomId)
        .set(ROOMS.HOTEL_ID, hotelId)
        .set(ROOMS.ROOM_NUMBER, "101")
        .set(ROOMS.ROOM_TYPE, RoomType.DOUBLE)
        .set(ROOMS.ROOM_STATUS, RoomStatus.ACTIVE)
        .set(ROOMS.PRICE_PER_NIGHT, new BigDecimal("125.50"))
        .set(ROOMS.CURRENCY, "EUR")
        .execute();
  }

  @AfterEach
  void clean() {
    dsl.deleteFrom(BOOKINGS).where(BOOKINGS.HOTEL_ID.eq(hotelId)).execute();
    dsl.deleteFrom(ROOMS).where(ROOMS.HOTEL_ID.eq(hotelId)).execute();
    dsl.deleteFrom(HOTELS).where(HOTELS.ID.eq(hotelId)).execute();
    dsl.deleteFrom(USERS).where(USERS.ID.eq(clientId)).execute();
  }

  @Test
  void exhaustedLockBudgetIsTemporaryAndReleasesAllTransactionState() throws Exception {
    var command =
        new CreateBookingCommand(
            hotelId, roomId, LocalDate.parse("2030-06-05"), LocalDate.parse("2030-06-07"));
    try (var connection = dataSource.getConnection()) {
      connection.setAutoCommit(false);
      try {
        DSL.using(connection, dsl.dialect(), dsl.settings())
            .selectFrom(ROOMS)
            .where(ROOMS.ID.eq(roomId))
            .forUpdate()
            .fetchOne();
        long started = System.nanoTime();
        var result = bookings.create(clientId, command);
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);
        assertInstanceOf(BookingMutationResult.TemporarilyUnavailable.class, result);
        assertTrue(
            elapsed.compareTo(RETRY_BUDGET.plus(MAX_BACKOFF).plus(SCHEDULING_ALLOWANCE)) < 0,
            () ->
                "Lock contention exceeded the retry budget, one backoff and scheduling allowance: "
                    + elapsed);
        assertEquals(0, dsl.fetchCount(BOOKINGS, BOOKINGS.ROOM_ID.eq(roomId)));
        assertEquals(
            0L,
            dsl.select(ROOMS.BOOKING_REVISION)
                .from(ROOMS)
                .where(ROOMS.ID.eq(roomId))
                .fetchOne(ROOMS.BOOKING_REVISION)
                .longValue());
        connection.commit();

        var fresh =
            assertInstanceOf(
                BookingMutationResult.Success.class,
                assertTimeout(
                    RETRY_BUDGET.plus(MAX_BACKOFF).plus(SCHEDULING_ALLOWANCE),
                    () -> bookings.create(clientId, command)));
        assertEquals(roomId, fresh.booking().roomId());
        assertEquals(1, dsl.fetchCount(BOOKINGS, BOOKINGS.ROOM_ID.eq(roomId)));
      } finally {
        connection.rollback();
      }
    }
  }
}
