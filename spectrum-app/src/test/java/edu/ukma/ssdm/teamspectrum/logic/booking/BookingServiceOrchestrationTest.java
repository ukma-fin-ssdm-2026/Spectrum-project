/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Bookings.BOOKINGS;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import edu.ukma.ssdm.teamspectrum.logic.common.db.RetryingTransactions;
import edu.ukma.ssdm.teamspectrum.logic.hotel.HotelRepositoryImpl;
import edu.ukma.ssdm.teamspectrum.logic.hotelsettings.HotelBookingSettings;
import edu.ukma.ssdm.teamspectrum.logic.hotelsettings.HotelBookingSettingsRepositoryImpl;
import edu.ukma.ssdm.teamspectrum.logic.hotelsettings.HotelBookingSettingsResult;
import edu.ukma.ssdm.teamspectrum.logic.room.RoomRepositoryImpl;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jooq.DSLContext;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.jooq.tools.jdbc.MockConnection;
import org.jooq.tools.jdbc.MockResult;
import org.junit.jupiter.api.Test;

class BookingServiceOrchestrationTest {
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"), ZoneOffset.UTC);

  private static BookingServiceImpl service(RetryingTransactions transactions) {
    return new BookingServiceImpl(
        new BookingRepositoryImpl(),
        mock(HotelRepositoryImpl.class),
        mock(RoomRepositoryImpl.class),
        transactions,
        CLOCK);
  }

  @Test
  void exhaustedTransactionsProduceFeatureSpecificResults() {
    var transactions = mock(RetryingTransactions.class);
    doAnswer(invocation -> invocation.<Supplier<?>>getArgument(1).get())
        .when(transactions)
        .execute(any(), any());
    var repository = service(transactions);
    UUID id = UUID.randomUUID();
    var actor = new BookingActor(id, false);
    assertInstanceOf(
        BookingMutationResult.TemporarilyUnavailable.class,
        repository.create(
            id, new CreateBookingCommand(id, LocalDate.of(2030, 2, 1), LocalDate.of(2030, 2, 2))));
    assertInstanceOf(BookingMutationResult.TemporarilyUnavailable.class, repository.approve(id));
    assertInstanceOf(
        BookingMutationResult.TemporarilyUnavailable.class,
        repository.cancel(id, actor, new CancelBookingCommand(null)));
    assertInstanceOf(
        BookingLookupResult.TemporarilyUnavailable.class, repository.findById(id, actor));
    assertInstanceOf(
        BookingPageResult.TemporarilyUnavailable.class,
        repository.findPage(actor, new BookingSearchCriteria(null, null, null), 0, 10));
    assertEquals(
        new BookingExpirationResult.TemporarilyUnavailable(0), repository.expireDueBookings(10));
    var settings = new HotelBookingSettingsRepositoryImpl(transactions);
    assertInstanceOf(
        HotelBookingSettingsResult.TemporarilyUnavailable.class, settings.findByHotelId(id));
    assertInstanceOf(
        HotelBookingSettingsResult.TemporarilyUnavailable.class,
        settings.update(id, new HotelBookingSettings(3600, LocalTime.NOON, "UTC")));
  }

  @Test
  void expirationReportsAlreadyCommittedProgressWhenNextRoomIsUnavailable() {
    var transactions = mock(RetryingTransactions.class);
    var attempts = new AtomicInteger();
    DSLContext records = DSL.using(SQLDialect.POSTGRES);
    var candidates = records.newResult(BOOKINGS.HOTEL_ID, BOOKINGS.ROOM_ID);
    candidates.add(
        records
            .newRecord(BOOKINGS.HOTEL_ID, BOOKINGS.ROOM_ID)
            .values(UUID.randomUUID(), UUID.randomUUID()));
    candidates.add(
        records
            .newRecord(BOOKINGS.HOTEL_ID, BOOKINGS.ROOM_ID)
            .values(UUID.randomUUID(), UUID.randomUUID()));
    DSLContext query =
        DSL.using(
            new MockConnection(
                context -> new MockResult[] {new MockResult(candidates.size(), candidates)}),
            SQLDialect.POSTGRES);
    doAnswer(
            invocation ->
                switch (attempts.incrementAndGet()) {
                  case 1 -> invocation.<Function<DSLContext, ?>>getArgument(0).apply(query);
                  case 2 -> Optional.of(1);
                  default -> invocation.<Supplier<?>>getArgument(1).get();
                })
        .when(transactions)
        .execute(any(), any());
    assertEquals(
        new BookingExpirationResult.TemporarilyUnavailable(1),
        service(transactions).expireDueBookings(3));
    assertEquals(3, attempts.get());
  }

  @Test
  void unexpectedFailuresRemainFailures() {
    var transactions = mock(RetryingTransactions.class);
    var failure = new IllegalStateException("unexpected database programming failure");
    doThrow(failure).when(transactions).execute(any(), any());
    assertSame(
        failure,
        assertThrows(
            IllegalStateException.class,
            () ->
                service(transactions)
                    .findById(UUID.randomUUID(), new BookingActor(UUID.randomUUID(), true))));
  }
}
