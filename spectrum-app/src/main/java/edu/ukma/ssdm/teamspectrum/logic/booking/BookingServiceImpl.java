/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

import edu.ukma.ssdm.teamspectrum.logic.common.db.RetryingTransactions;
import edu.ukma.ssdm.teamspectrum.logic.hotel.HotelRepositoryImpl;
import edu.ukma.ssdm.teamspectrum.logic.room.RoomRepositoryImpl;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;

@ApplicationScoped
public class BookingServiceImpl implements BookingService {
  private final BookingRepositoryImpl repository;
  private final HotelRepositoryImpl hotels;
  private final RoomRepositoryImpl rooms;
  private final RetryingTransactions transactions;
  private final Clock clock;

  @Inject
  @SuppressFBWarnings(
      value = "EI_EXPOSE_REP2",
      justification = "CDI injects intentionally shared repository and transaction dependencies")
  public BookingServiceImpl(
      BookingRepositoryImpl repository,
      HotelRepositoryImpl hotels,
      RoomRepositoryImpl rooms,
      RetryingTransactions transactions,
      Clock clock) {
    this.repository = repository;
    this.hotels = hotels;
    this.rooms = rooms;
    this.transactions = transactions;
    this.clock = clock;
  }

  public BookingMutationResult create(UUID clientId, CreateBookingCommand command) {
    return transactions.execute(
        tx -> createInTransaction(tx, clientId, command),
        BookingMutationResult.TemporarilyUnavailable::new);
  }

  private BookingMutationResult createInTransaction(
      DSLContext tx, UUID clientId, CreateBookingCommand command) {
    var hotelId = rooms.findHotelId(tx, command.roomId());
    if (hotelId.isEmpty()) return new BookingMutationResult.NotFound();
    var inventory = lockInventory(tx, hotelId.orElseThrow(), command.roomId(), false);
    if (inventory.isEmpty()) return new BookingMutationResult.NotFound();
    var locked = inventory.orElseThrow();
    var booking =
        BookingFactory.create(
            UUID.randomUUID(), clientId, command, locked.snapshot(), locked.now());
    if (booking.isEmpty()) return new BookingMutationResult.Conflict();
    expireRoom(tx, command.roomId(), locked.now(), Integer.MAX_VALUE);
    if (repository.hasOverlap(tx, command, locked.now()))
      return new BookingMutationResult.Conflict();
    repository.insert(tx, booking.orElseThrow());
    return new BookingMutationResult.Success(booking.orElseThrow());
  }

  private Optional<LockedInventory> lockInventory(
      DSLContext tx, UUID hotelId, UUID roomId, boolean skipLocked) {
    var hotel = hotels.lockForBooking(tx, hotelId, skipLocked);
    if (hotel.isEmpty()) return Optional.empty();
    var room = rooms.lockForBooking(tx, hotelId, roomId, skipLocked);
    if (room.isEmpty()) return Optional.empty();
    var settings = hotel.orElseThrow();
    var physicalRoom = room.orElseThrow();
    var snapshot =
        new BookingFactory.InventorySnapshot(
            settings.hotelId(),
            physicalRoom.active(),
            settings.pendingBookingExpirationSeconds(),
            settings.checkInTime(),
            settings.timeZone(),
            physicalRoom.pricePerNight(),
            physicalRoom.currency());
    // Locks and the revision write must complete before time-sensitive decisions are sampled.
    return Optional.of(new LockedInventory(snapshot, clock.instant()));
  }

  public BookingMutationResult approve(UUID bookingId) {
    return transactions.execute(
        tx ->
            changeInTransaction(
                tx,
                bookingId,
                (booking, now) ->
                    switch (BookingPolicy.approval(booking)) {
                      case UNCHANGED -> new BookingMutationResult.Success(booking);
                      case CONFLICT, FORBIDDEN -> new BookingMutationResult.Conflict();
                      case APPLY -> persistLifecycle(tx, BookingPolicy.approved(booking, now));
                    }),
        BookingMutationResult.TemporarilyUnavailable::new);
  }

  public BookingMutationResult cancel(
      UUID bookingId, BookingActor actor, CancelBookingCommand command) {
    return transactions.execute(
        tx ->
            changeInTransaction(
                tx,
                bookingId,
                (booking, now) ->
                    switch (BookingPolicy.cancellation(booking, actor, now)) {
                      case FORBIDDEN -> new BookingMutationResult.Forbidden();
                      case UNCHANGED -> new BookingMutationResult.Success(booking);
                      case CONFLICT -> new BookingMutationResult.Conflict();
                      case APPLY ->
                          persistLifecycle(
                              tx, BookingPolicy.cancelled(booking, now, command.reason()));
                    }),
        BookingMutationResult.TemporarilyUnavailable::new);
  }

  private BookingMutationResult changeInTransaction(
      DSLContext tx, UUID bookingId, Change operation) {
    var identity = repository.findInventory(tx, bookingId);
    if (identity.isEmpty()) return new BookingMutationResult.NotFound();
    var ids = identity.orElseThrow();
    var inventory = lockInventory(tx, ids.hotelId(), ids.roomId(), false);
    if (inventory.isEmpty()) return new BookingMutationResult.NotFound();
    Instant now = inventory.orElseThrow().now();
    expireRoom(tx, ids.roomId(), now, Integer.MAX_VALUE);
    var booking = repository.findByIdForUpdate(tx, bookingId);
    return booking
        .map(value -> operation.apply(BookingPolicy.effective(value, now), now))
        .orElseGet(BookingMutationResult.NotFound::new);
  }

  private BookingMutationResult persistLifecycle(DSLContext tx, BookingRecord booking) {
    repository.persistLifecycle(tx, booking);
    return new BookingMutationResult.Success(booking);
  }

  public BookingLookupResult findById(UUID bookingId, BookingActor actor) {
    return transactions.execute(
        tx -> {
          var row = repository.findById(tx, bookingId);
          if (row.isEmpty()) return new BookingLookupResult.NotFound();
          var booking = BookingPolicy.effective(row.orElseThrow(), clock.instant());
          return BookingPolicy.visibleTo(booking, actor)
              ? new BookingLookupResult.Found(booking)
              : new BookingLookupResult.Forbidden();
        },
        BookingLookupResult.TemporarilyUnavailable::new);
  }

  public BookingPageResult findPage(
      BookingActor actor, BookingSearchCriteria criteria, int offset, int limit) {
    return transactions.execute(
        tx -> {
          Instant now = clock.instant();
          var page =
              repository.findPage(
                  tx, actor.worker() ? null : actor.userId(), criteria, offset, limit, now);
          var effective =
              page.bookings().stream()
                  .map(booking -> BookingPolicy.effective(booking, now))
                  .toList();
          return new BookingPageResult.Success(new BookingPage(effective, page.total()));
        },
        BookingPageResult.TemporarilyUnavailable::new);
  }

  public BookingExpirationResult expireDueBookings(int batchSize) {
    Optional<List<BookingRepositoryImpl.InventoryIdentity>> due =
        transactions.execute(
            tx -> Optional.of(repository.findDueRooms(tx, batchSize, clock.instant())),
            Optional::empty);
    if (due.isEmpty()) return new BookingExpirationResult.TemporarilyUnavailable(0);
    int expired = 0;
    for (var room : due.orElseThrow()) {
      int remaining = batchSize - expired;
      if (remaining <= 0) break;
      Optional<Integer> changed =
          transactions.execute(
              tx -> {
                var inventory = lockInventory(tx, room.hotelId(), room.roomId(), true);
                return Optional.of(
                    inventory
                        .map(locked -> expireRoom(tx, room.roomId(), locked.now(), remaining))
                        .orElse(0));
              },
              Optional::empty);
      if (changed.isEmpty()) return new BookingExpirationResult.TemporarilyUnavailable(expired);
      expired += changed.orElseThrow();
    }
    return new BookingExpirationResult.Success(expired);
  }

  private int expireRoom(DSLContext tx, UUID roomId, Instant now, int limit) {
    return repository.expireRoom(tx, roomId, now, limit, BookingPolicy.EXPIRATION_REASON);
  }

  private record LockedInventory(BookingFactory.InventorySnapshot snapshot, Instant now) {}

  private interface Change {
    BookingMutationResult apply(BookingRecord booking, Instant now);
  }
}
