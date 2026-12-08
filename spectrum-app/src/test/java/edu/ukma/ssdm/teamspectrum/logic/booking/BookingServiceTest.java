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
import edu.ukma.ssdm.teamspectrum.logic.common.db.BookingAvailability;
import edu.ukma.ssdm.teamspectrum.logic.common.db.RetryingTransactions;
import edu.ukma.ssdm.teamspectrum.logic.common.repository.RepositoryTestProfile;
import edu.ukma.ssdm.teamspectrum.logic.hotel.HotelRepositoryImpl;
import edu.ukma.ssdm.teamspectrum.logic.hotelsettings.HotelBookingSettings;
import edu.ukma.ssdm.teamspectrum.logic.hotelsettings.HotelBookingSettingsResult;
import edu.ukma.ssdm.teamspectrum.logic.hotelsettings.HotelBookingSettingsService;
import edu.ukma.ssdm.teamspectrum.logic.room.RoomMutationResult;
import edu.ukma.ssdm.teamspectrum.logic.room.RoomRepository;
import edu.ukma.ssdm.teamspectrum.logic.room.RoomService;
import edu.ukma.ssdm.teamspectrum.logic.room.UpdateRoomCommand;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Real independent PostgreSQL transactions, controlled by one application clock. */
@QuarkusTest
@TestProfile(BookingServiceTest.Profile.class)
@Tag("integration")
class BookingServiceTest {
  private static final Instant NOW = Instant.parse("2030-06-01T09:00:00Z");
  @Inject DSLContext dsl;
  @Inject BookingService bookings;
  @Inject RetryingTransactions transactions;
  @Inject HotelBookingSettingsService settings;
  @Inject BookingExpirationScheduler scheduler;
  @Inject DataSource dataSource;
  @Inject BookingService expiration;
  @Inject HotelRepositoryImpl hotelRepository;
  @Inject RoomRepository roomRepository;
  @Inject RoomService rooms;
  @InjectMock Clock clock;
  private final AtomicReference<Instant> time = new AtomicReference<>(NOW);
  private UUID hotelId, roomId, clientId;

  public static class Profile extends RepositoryTestProfile {
    public Map<String, String> getConfigOverrides() {
      var config = new HashMap<>(super.getConfigOverrides());
      config.put("quarkus.scheduler.enabled", "false");
      return config;
    }
  }

  @BeforeEach
  void seed() {
    time.set(NOW);
    when(clock.instant()).thenAnswer(invocation -> time.get());
    when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    hotelId = UUID.randomUUID();
    roomId = UUID.randomUUID();
    clientId = UUID.randomUUID();
    dsl.insertInto(USERS)
        .set(USERS.ID, clientId)
        .set(USERS.EMAIL, clientId + "@booking.test")
        .set(USERS.PASSWORD_HASH, "unused")
        .set(USERS.ROLE, UserRole.CLIENT)
        .execute();
    insertHotel(hotelId);
    insertRoom(roomId, "101");
  }

  private void insertHotel(UUID id) {
    dsl.insertInto(HOTELS)
        .set(HOTELS.ID, id)
        .set(HOTELS.NAME, id.toString())
        .set(HOTELS.PRICE_PER_NIGHT, BigDecimal.TEN)
        .set(HOTELS.RATING, 4.0)
        .execute();
  }

  private void insertRoom(UUID id, String roomNumber) {
    dsl.insertInto(ROOMS)
        .set(ROOMS.ID, id)
        .set(ROOMS.HOTEL_ID, hotelId)
        .set(ROOMS.ROOM_NUMBER, roomNumber)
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
  void snapshotsPriceZonePolicyAndHalfOpenDates() {
    var row = success(create("2030-06-05", "2030-06-07"));
    assertEquals(NOW, row.createdAt());
    assertEquals(Instant.parse("2030-06-05T12:00:00Z"), row.checkInAt());
    assertEquals(Instant.parse("2030-06-04T12:00:00Z"), row.expiresAt());
    assertEquals(new BigDecimal("251.00"), row.totalPrice());
    assertInstanceOf(BookingMutationResult.Conflict.class, create("2030-06-06", "2030-06-08"));
    assertInstanceOf(BookingMutationResult.Success.class, create("2030-06-07", "2030-06-08"));
    settings.update(
        hotelId,
        new HotelBookingSettings(600, LocalTime.NOON, LocalTime.of(11, 0), "America/New_York"));
    dsl.update(ROOMS)
        .set(ROOMS.PRICE_PER_NIGHT, BigDecimal.ONE)
        .where(ROOMS.ID.eq(roomId))
        .execute();
    assertEquals(row, found(bookings.findById(row.id(), actor())));
  }

  @Test
  void createRejectsRoomThatBelongsToAnotherHotel() {
    UUID otherHotelId = UUID.randomUUID();
    insertHotel(otherHotelId);
    try {
      var command =
          new CreateBookingCommand(
              otherHotelId, roomId, LocalDate.of(2030, 6, 5), LocalDate.of(2030, 6, 7));
      assertInstanceOf(BookingMutationResult.NotFound.class, bookings.create(clientId, command));
      assertEquals(0, dsl.fetchCount(BOOKINGS, BOOKINGS.ROOM_ID.eq(roomId)));
    } finally {
      dsl.deleteFrom(HOTELS).where(HOTELS.ID.eq(otherHotelId)).execute();
    }
  }

  @Test
  void exactExpirationIsEffectiveBeforeSweepWithoutWritingCancellation() {
    var original = success(create("2030-06-05", "2030-06-07"));
    time.set(original.expiresAt());
    var expired = found(bookings.findById(original.id(), actor()));
    assertEquals(BookingStatus.CANCELLED, expired.status());
    assertEquals(original.expiresAt(), expired.cancelledAt());
    assertEquals(BookingPolicy.EXPIRATION_REASON, expired.cancellationReason());
    assertEquals(
        0,
        page(bookings.findPage(
                actor(), new BookingSearchCriteria(null, null, BookingStatus.PENDING), 0, 10))
            .total());
    assertEquals(
        1,
        page(bookings.findPage(
                actor(), new BookingSearchCriteria(null, null, BookingStatus.CANCELLED), 0, 10))
            .total());
    assertInstanceOf(BookingMutationResult.Conflict.class, bookings.approve(original.id()));
    assertPendingInDatabase(original.id());
    assertEquals(
        expired,
        success(
            bookings.cancel(original.id(), actor(), new CancelBookingCommand("changed plans"))));
    assertPendingInDatabase(original.id());
    assertInstanceOf(BookingMutationResult.Success.class, create("2030-06-05", "2030-06-07"));
    assertPendingInDatabase(original.id());

    assertEquals(1, scheduler.expireDueBookings());
    var persisted = dsl.selectFrom(BOOKINGS).where(BOOKINGS.ID.eq(original.id())).fetchSingle();
    assertEquals(BookingStatus.CANCELLED.name(), persisted.getStatus().name());
    assertEquals(original.expiresAt(), persisted.getCancelledAt().toInstant());
    assertEquals(BookingPolicy.EXPIRATION_REASON, persisted.getCancellationReason());
  }

  @Test
  void bookingsCreatedExactlyAtCutoffRemainExemptForever() {
    time.set(Instant.parse("2030-06-04T12:00:00Z"));
    var late = success(create("2030-06-05", "2030-06-07"));
    assertNull(late.expiresAt());
    time.set(late.checkInAt().plusSeconds(86400));
    assertEquals(0, scheduler.expireDueBookings());
    assertEquals(BookingStatus.PENDING, found(bookings.findById(late.id(), actor())).status());
    assertEquals(
        1,
        page(bookings.findPage(
                actor(), new BookingSearchCriteria(null, null, BookingStatus.PENDING), 0, 10))
            .total());
    assertInstanceOf(
        BookingMutationResult.Conflict.class,
        bookings.cancel(late.id(), actor(), new CancelBookingCommand("late")));
    assertInstanceOf(BookingMutationResult.Success.class, bookings.approve(late.id()));
    assertInstanceOf(
        BookingMutationResult.Success.class,
        bookings.cancel(
            late.id(),
            new BookingActor(UUID.randomUUID(), true),
            new CancelBookingCommand("worker override")));
  }

  @Test
  void schedulerIsIdempotentAndUsesTheExpirationInstant() {
    var row = success(create("2030-06-05", "2030-06-07"));
    time.set(row.expiresAt().plusSeconds(900));
    assertEquals(1, scheduler.expireDueBookings());
    assertEquals(0, scheduler.expireDueBookings());
    var persisted = dsl.selectFrom(BOOKINGS).where(BOOKINGS.ID.eq(row.id())).fetchOne();
    assertEquals(BookingStatus.CANCELLED.name(), persisted.getStatus().name());
    assertEquals(row.expiresAt(), persisted.getCancelledAt().toInstant());
  }

  @Test
  void approvalAndClientCancellationPreserveApplicationTimestamps() {
    var row = success(create("2030-06-05", "2030-06-07"));
    time.set(NOW.plusSeconds(10));
    var approved = success(bookings.approve(row.id()));
    assertEquals(time.get(), approved.approvedAt());
    assertEquals(approved, success(bookings.approve(row.id())));
    assertInstanceOf(
        BookingLookupResult.Forbidden.class,
        bookings.findById(row.id(), new BookingActor(UUID.randomUUID(), false)));
    var revision =
        dsl.select(ROOMS.BOOKING_REVISION)
            .from(ROOMS)
            .where(ROOMS.ID.eq(roomId))
            .fetchSingle(ROOMS.BOOKING_REVISION);
    assertInstanceOf(
        BookingMutationResult.Forbidden.class,
        bookings.cancel(
            row.id(),
            new BookingActor(UUID.randomUUID(), false),
            new CancelBookingCommand("stranger")));
    assertEquals(
        revision,
        dsl.select(ROOMS.BOOKING_REVISION)
            .from(ROOMS)
            .where(ROOMS.ID.eq(roomId))
            .fetchSingle(ROOMS.BOOKING_REVISION));
    time.set(NOW.plusSeconds(20));
    var cancelled =
        success(bookings.cancel(row.id(), actor(), new CancelBookingCommand("changed plans")));
    assertEquals(time.get(), cancelled.cancelledAt());
    assertEquals("changed plans", cancelled.cancellationReason());
    time.set(row.checkInAt());
    assertEquals(
        cancelled,
        success(bookings.cancel(row.id(), actor(), new CancelBookingCommand("retry reason"))));
    assertEquals(approved.approvedAt(), cancelled.approvedAt());
  }

  @Test
  void settingsAffectOnlyFutureSnapshotsIncludingDst() {
    assertEquals(
        new HotelBookingSettings(86400, LocalTime.of(15, 0), LocalTime.of(11, 0), "Europe/Kyiv"),
        settingsSuccess(settings.findByHotelId(hotelId)));
    settings.update(
        hotelId,
        new HotelBookingSettings(
            3600, LocalTime.of(15, 0), LocalTime.of(11, 0), "America/New_York"));
    time.set(Instant.parse("2030-03-01T00:00:00Z"));
    var row = success(create("2030-03-09", "2030-03-10"));
    var checkOut = Instant.parse("2030-03-10T15:00:00Z");
    assertEquals(Instant.parse("2030-03-09T20:00:00Z"), row.checkInAt());
    assertEquals(Instant.parse("2030-03-09T19:00:00Z"), row.expiresAt());
    assertEquals(checkOut, row.checkOutAt());

    settings.update(
        hotelId,
        new HotelBookingSettings(3600, LocalTime.of(15, 0), LocalTime.NOON, "America/New_York"));
    var next = success(create("2030-03-10", "2030-03-11"));
    assertEquals(Instant.parse("2030-03-11T16:00:00Z"), next.checkOutAt());
    assertEquals(checkOut, found(bookings.findById(row.id(), actor())).checkOutAt());
    assertInstanceOf(
        HotelBookingSettingsResult.NotFound.class,
        settings.update(
            UUID.randomUUID(),
            new HotelBookingSettings(1, LocalTime.NOON, LocalTime.of(11, 0), "UTC")));
  }

  @Test
  void simultaneousRealTransactionsProduceOneBooking() throws Exception {
    var start = new CountDownLatch(1);
    try (var pool = Executors.newFixedThreadPool(2)) {
      var first =
          pool.submit(
              () -> {
                await(start);
                return create("2030-06-05", "2030-06-07");
              });
      var second =
          pool.submit(
              () -> {
                await(start);
                return create("2030-06-05", "2030-06-07");
              });
      start.countDown();
      var a = first.get(15, TimeUnit.SECONDS);
      var b = second.get(15, TimeUnit.SECONDS);
      assertTrue(
          (a instanceof BookingMutationResult.Success
                  && b instanceof BookingMutationResult.Conflict)
              || (b instanceof BookingMutationResult.Success
                  && a instanceof BookingMutationResult.Conflict));
      assertEquals(1, dsl.fetchCount(BOOKINGS, BOOKINGS.ROOM_ID.eq(roomId)));
    }
  }

  @Test
  void staleRepeatableReadSnapshotMustRestartAfterAnotherWriterBumpsRevision() throws Exception {
    var staleSnapshot = new CountDownLatch(1);
    var winnerCommitted = new CountDownLatch(1);
    var attempts = new AtomicInteger();
    try (var pool = Executors.newSingleThreadExecutor()) {
      var loser =
          pool.submit(
              () ->
                  transactions.execute(
                      tx -> {
                        tx.select(ROOMS.BOOKING_REVISION)
                            .from(ROOMS)
                            .where(ROOMS.ID.eq(roomId))
                            .fetchOne();
                        if (attempts.incrementAndGet() == 1) {
                          staleSnapshot.countDown();
                          await(winnerCommitted);
                        }
                        hotelRepository.lockForBooking(tx, hotelId).orElseThrow();
                        roomRepository.lockForBooking(tx, hotelId, roomId).orElseThrow();
                        Instant now = clock.instant();
                        return tx.fetchExists(
                            DSL.selectOne()
                                .where(
                                    BookingAvailability.blocking(
                                        roomId,
                                        LocalDate.parse("2030-06-05"),
                                        LocalDate.parse("2030-06-07"),
                                        now)));
                      },
                      () -> false));
      assertTrue(staleSnapshot.await(5, TimeUnit.SECONDS));
      success(create("2030-06-05", "2030-06-07"));
      winnerCommitted.countDown();
      assertTrue(loser.get(15, TimeUnit.SECONDS));
      assertTrue(
          attempts.get() >= 2,
          "An old RR snapshot must be discarded, not reused after a row lock wait");
    } finally {
      winnerCommitted.countDown();
    }
  }

  @Test
  void creationSamplesClockAfterWaitingForInventoryLock() throws Exception {
    try (var connection = dataSource.getConnection();
        var pool = Executors.newSingleThreadExecutor()) {
      connection.setAutoCommit(false);
      var holding = DSL.using(connection, dsl.dialect(), dsl.settings());
      holding.selectFrom(ROOMS).where(ROOMS.ID.eq(roomId)).forUpdate().fetchOne();
      int blocker = holding.fetchOne("select pg_backend_pid()").get(0, int.class);
      var creation = pool.submit(() -> create("2030-06-05", "2030-06-07"));
      try {
        awaitBlockedBy(blocker);
        time.set(Instant.parse("2030-06-05T12:00:00Z"));
        connection.commit();
        assertInstanceOf(BookingMutationResult.Conflict.class, creation.get(15, TimeUnit.SECONDS));
        assertEquals(0, dsl.fetchCount(BOOKINGS, BOOKINGS.ROOM_ID.eq(roomId)));
      } finally {
        connection.rollback();
      }
    }
  }

  @Test
  void concurrentSweepsExpireBookingOnceWhileRoomIsLocked() throws Exception {
    var row = success(create("2030-06-05", "2030-06-07"));
    time.set(row.expiresAt());
    try (var connection = dataSource.getConnection()) {
      connection.setAutoCommit(false);
      DSL.using(connection, dsl.dialect(), dsl.settings())
          .selectFrom(ROOMS)
          .where(ROOMS.ID.eq(roomId))
          .forUpdate()
          .fetchOne();
      var start = new CountDownLatch(1);
      try (var pool = Executors.newFixedThreadPool(2)) {
        var first =
            pool.submit(
                () -> {
                  await(start);
                  return scheduler.expireDueBookings();
                });
        var second =
            pool.submit(
                () -> {
                  await(start);
                  return scheduler.expireDueBookings();
                });
        start.countDown();
        assertEquals(1, first.get(15, TimeUnit.SECONDS) + second.get(15, TimeUnit.SECONDS));
      } finally {
        connection.rollback();
      }
    }
  }

  @Test
  void concurrentCreateProtectsInventoryFromRoomDeactivation() throws Exception {
    var reached = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var gated = new AtomicReference<Thread>();
    gateClock(gated, reached, release);
    try (var pool = Executors.newFixedThreadPool(2)) {
      var creation =
          pool.submit(
              () -> {
                gated.set(Thread.currentThread());
                return create("2030-06-05", "2030-06-07");
              });
      try {
        assertTrue(reached.await(5, TimeUnit.SECONDS));
        var deactivation =
            pool.submit(
                () ->
                    rooms.update(
                        hotelId,
                        roomId,
                        new UpdateRoomCommand(
                            null,
                            null,
                            null,
                            edu.ukma.ssdm.teamspectrum.logic.room.RoomStatus.INACTIVE,
                            null)));
        awaitWaitingQuery("hotels");
        release.countDown();
        success(creation.get(15, TimeUnit.SECONDS));
        assertInstanceOf(
            RoomMutationResult.BookingConflict.class, deactivation.get(15, TimeUnit.SECONDS));
        assertEquals(
            RoomStatus.ACTIVE,
            dsl.select(ROOMS.ROOM_STATUS)
                .from(ROOMS)
                .where(ROOMS.ID.eq(roomId))
                .fetchOne(ROOMS.ROOM_STATUS));
      } finally {
        release.countDown();
      }
    }
  }

  @Test
  void approvalAtExpirationWhileSweepCompetesCannotRevivePendingBooking() throws Exception {
    var row = success(create("2030-06-05", "2030-06-07"));
    time.set(row.expiresAt().minusSeconds(1));
    var reached = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var gated = new AtomicReference<Thread>();
    gateClock(gated, reached, release);
    try (var pool = Executors.newSingleThreadExecutor()) {
      var approval =
          pool.submit(
              () -> {
                gated.set(Thread.currentThread());
                return bookings.approve(row.id());
              });
      try {
        assertTrue(reached.await(5, TimeUnit.SECONDS));
        time.set(row.expiresAt());
        assertEquals(1, scheduler.expireDueBookings());
        release.countDown();
        assertInstanceOf(BookingMutationResult.Conflict.class, approval.get(15, TimeUnit.SECONDS));
        assertEquals(BookingStatus.CANCELLED, found(bookings.findById(row.id(), actor())).status());
        assertEquals(row.expiresAt(), found(bookings.findById(row.id(), actor())).cancelledAt());
      } finally {
        release.countDown();
      }
    }
  }

  @Test
  void concurrentSettingsUpdateAndCreateProduceCoherentPolicySnapshots() throws Exception {
    var reached = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var gated = new AtomicReference<Thread>();
    gateClock(gated, reached, release);
    var changed =
        new HotelBookingSettings(
            7200, LocalTime.of(18, 0), LocalTime.of(11, 0), "America/New_York");
    try (var pool = Executors.newFixedThreadPool(2)) {
      var creation =
          pool.submit(
              () -> {
                gated.set(Thread.currentThread());
                return create("2030-06-05", "2030-06-07");
              });
      try {
        assertTrue(reached.await(5, TimeUnit.SECONDS));
        var update = pool.submit(() -> settings.update(hotelId, changed));
        awaitWaitingQuery("hotels");
        release.countDown();
        var original = success(creation.get(15, TimeUnit.SECONDS));
        assertEquals(Instant.parse("2030-06-05T12:00:00Z"), original.checkInAt());
        assertEquals(Instant.parse("2030-06-04T12:00:00Z"), original.expiresAt());
        assertEquals(changed, settingsSuccess(update.get(15, TimeUnit.SECONDS)));
        var next = success(create("2030-06-08", "2030-06-09"));
        assertEquals(Instant.parse("2030-06-08T22:00:00Z"), next.checkInAt());
        assertEquals(Instant.parse("2030-06-08T20:00:00Z"), next.expiresAt());
      } finally {
        release.countDown();
      }
    }
  }

  @Test
  void schedulerExpiresAllDueBookingsAcrossRoomsInOneSweep() {
    UUID secondRoomId = UUID.randomUUID();
    insertRoom(secondRoomId, "102");
    var first = success(create("2030-06-05", "2030-06-06"));
    success(create("2030-06-06", "2030-06-07"));
    success(
        bookings.create(
            clientId,
            new CreateBookingCommand(
                hotelId, secondRoomId, LocalDate.of(2030, 6, 5), LocalDate.of(2030, 6, 6))));
    time.set(first.expiresAt().plusSeconds(86400 * 3));
    assertEquals(3, expired(expiration.expireDueBookings()));
    assertEquals(
        0,
        dsl.fetchCount(
            BOOKINGS,
            BOOKINGS
                .HOTEL_ID
                .eq(hotelId)
                .and(
                    BOOKINGS.STATUS.eq(
                        edu.ukma.ssdm.teamspectrum.db.jooq.enums.BookingStatus.PENDING))));
    assertEquals(0, expired(expiration.expireDueBookings()));
  }

  private void gateClock(
      AtomicReference<Thread> gated, CountDownLatch reached, CountDownLatch release) {
    var intercepted = new AtomicBoolean();
    when(clock.instant())
        .thenAnswer(
            invocation -> {
              if (Thread.currentThread() == gated.get() && intercepted.compareAndSet(false, true)) {
                reached.countDown();
                await(release);
              }
              return time.get();
            });
  }

  private void awaitWaitingQuery(String table) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (System.nanoTime() < deadline) {
      if (dsl.fetchOne(
              "select exists(select 1 from pg_stat_activity where wait_event_type='Lock' and query"
                  + " like ?)",
              "%" + table + "%")
          .get(0, boolean.class)) return;
      Thread.sleep(10);
    }
    fail("The competing PostgreSQL transaction never waited for the expected inventory lock");
  }

  private void awaitBlockedBy(int blocker) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (System.nanoTime() < deadline) {
      if (dsl.fetchOne(
              "select exists(select 1 from pg_stat_activity where ? = any(pg_blocking_pids(pid)))",
              blocker)
          .get(0, boolean.class)) return;
      Thread.sleep(10);
    }
    fail("The competing PostgreSQL transaction never waited on the held room lock");
  }

  private BookingActor actor() {
    return new BookingActor(clientId, false);
  }

  private void assertPendingInDatabase(UUID bookingId) {
    var persisted = dsl.selectFrom(BOOKINGS).where(BOOKINGS.ID.eq(bookingId)).fetchSingle();
    assertEquals(BookingStatus.PENDING.name(), persisted.getStatus().name());
    assertNull(persisted.getCancelledAt());
    assertNull(persisted.getCancellationReason());
  }

  private BookingMutationResult create(String in, String out) {
    return bookings.create(
        clientId,
        new CreateBookingCommand(hotelId, roomId, LocalDate.parse(in), LocalDate.parse(out)));
  }

  private static BookingRecord found(BookingLookupResult result) {
    return assertInstanceOf(BookingLookupResult.Found.class, result).booking();
  }

  private static BookingPage page(BookingPageResult result) {
    return assertInstanceOf(BookingPageResult.Success.class, result).page();
  }

  private static HotelBookingSettings settingsSuccess(HotelBookingSettingsResult result) {
    return assertInstanceOf(HotelBookingSettingsResult.Success.class, result).settings();
  }

  private static int expired(BookingExpirationResult result) {
    return assertInstanceOf(BookingExpirationResult.Success.class, result).expired();
  }

  private static BookingRecord success(BookingMutationResult result) {
    return assertInstanceOf(BookingMutationResult.Success.class, result).booking();
  }

  private static void await(CountDownLatch latch) {
    try {
      if (!latch.await(10, TimeUnit.SECONDS))
        throw new IllegalStateException("Test synchronization timed out");
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(interrupted);
    }
  }
}
