/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

import edu.ukma.ssdm.teamspectrum.logic.common.db.RetryingTransactions;
import edu.ukma.ssdm.teamspectrum.logic.hotel.HotelRepositoryImpl;
import edu.ukma.ssdm.teamspectrum.logic.room.RoomRepository;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import org.jooq.DSLContext;

@ApplicationScoped
public class BookingServiceImpl implements BookingService {
  private final BookingRepositoryImpl repository;
  private final HotelRepositoryImpl hotels;
  private final RoomRepository rooms;
  private final RetryingTransactions transactions;
  private final Clock clock;

  @Inject
  @SuppressFBWarnings(
      value = "EI_EXPOSE_REP2",
      justification = "CDI injects intentionally shared repository and transaction dependencies")
  public BookingServiceImpl(
      BookingRepositoryImpl repository,
      HotelRepositoryImpl hotels,
      RoomRepository rooms,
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
    var inventory = lockInventory(tx, command.hotelId(), command.roomId());
    if (inventory.isEmpty()) return new BookingMutationResult.NotFound();
    var locked = inventory.orElseThrow();
    var booking =
        BookingFactory.create(
            UUID.randomUUID(), clientId, command, locked.snapshot(), locked.now());
    if (booking.isEmpty()) return new BookingMutationResult.Conflict();
    if (repository.hasOverlap(tx, command, locked.now()))
      return new BookingMutationResult.Conflict();
    repository.insert(tx, booking.orElseThrow());
    return new BookingMutationResult.Success(booking.orElseThrow());
  }

  private Optional<LockedInventory> lockInventory(DSLContext tx, UUID hotelId, UUID roomId) {
    var hotel = hotels.lockForBooking(tx, hotelId);
    if (hotel.isEmpty()) return Optional.empty();
    var room = rooms.lockForBooking(tx, hotelId, roomId);
    if (room.isEmpty()) return Optional.empty();
    var settings = hotel.orElseThrow();
    var physicalRoom = room.orElseThrow();
    var snapshot =
        new BookingFactory.InventorySnapshot(
            settings.hotelId(),
            physicalRoom.active(),
            settings.pendingBookingExpirationSeconds(),
            settings.checkInTime(),
            settings.checkOutTime(),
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
                clientId -> true,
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
                clientId -> BookingPolicy.visibleTo(clientId, actor),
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
      DSLContext tx, UUID bookingId, Predicate<UUID> mayActOnClientBooking, Change operation) {
    var identity = repository.findInventory(tx, bookingId);
    if (identity.isEmpty()) return new BookingMutationResult.NotFound();
    var ids = identity.orElseThrow();
    if (!mayActOnClientBooking.test(ids.clientId())) {
      return new BookingMutationResult.Forbidden();
    }
    var inventory = lockInventory(tx, ids.hotelId(), ids.roomId());
    if (inventory.isEmpty()) return new BookingMutationResult.NotFound();
    Instant now = inventory.orElseThrow().now();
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

  public BookingExpirationResult expireDueBookings() {
    return transactions.execute(
        tx ->
            new BookingExpirationResult.Success(repository.expireDueBookings(tx, clock.instant())),
        BookingExpirationResult.TemporarilyUnavailable::new);
  }

  private record LockedInventory(BookingFactory.InventorySnapshot snapshot, Instant now) {}

  private interface Change {
    BookingMutationResult apply(BookingRecord booking, Instant now);
  }
}
