/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Bookings.BOOKINGS;
import static edu.ukma.ssdm.teamspectrum.logic.common.db.BookingAvailability.timestamp;

import edu.ukma.ssdm.teamspectrum.db.jooq.tables.records.BookingsRecord;
import edu.ukma.ssdm.teamspectrum.logic.common.db.BookingAvailability;
import jakarta.enterprise.context.ApplicationScoped;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;

@ApplicationScoped
public class BookingRepositoryImpl {
  public Optional<InventoryIdentity> findInventory(DSLContext tx, UUID bookingId) {
    return tx.select(BOOKINGS.HOTEL_ID, BOOKINGS.ROOM_ID)
        .from(BOOKINGS)
        .where(BOOKINGS.ID.eq(bookingId))
        .fetchOptional(row -> new InventoryIdentity(row.value1(), row.value2()));
  }

  public Optional<BookingRecord> findById(DSLContext tx, UUID bookingId) {
    return tx.selectFrom(BOOKINGS)
        .where(BOOKINGS.ID.eq(bookingId))
        .fetchOptional(BookingRepositoryImpl::toBooking);
  }

  public Optional<BookingRecord> findByIdForUpdate(DSLContext tx, UUID bookingId) {
    return tx.selectFrom(BOOKINGS)
        .where(BOOKINGS.ID.eq(bookingId))
        .forUpdate()
        .fetchOptional(BookingRepositoryImpl::toBooking);
  }

  public void insert(DSLContext tx, BookingRecord booking) {
    tx.insertInto(BOOKINGS).set(toRow(booking)).execute();
  }

  public boolean hasOverlap(DSLContext tx, CreateBookingCommand command, Instant now) {
    return tx.fetchExists(
        DSL.selectOne()
            .where(
                BookingAvailability.blocking(
                    command.roomId(), command.checkIn(), command.checkOut(), now)));
  }

  public void persistLifecycle(DSLContext tx, BookingRecord booking) {
    tx.update(BOOKINGS)
        .set(
            BOOKINGS.STATUS,
            edu.ukma.ssdm.teamspectrum.db.jooq.enums.BookingStatus.valueOf(booking.status().name()))
        .set(BOOKINGS.APPROVED_AT, timestampOrNull(booking.approvedAt()))
        .set(BOOKINGS.CANCELLED_AT, timestampOrNull(booking.cancelledAt()))
        .set(BOOKINGS.CANCELLATION_REASON, booking.cancellationReason())
        .where(BOOKINGS.ID.eq(booking.id()))
        .execute();
  }

  public BookingPage findPage(
      DSLContext tx,
      UUID clientId,
      BookingSearchCriteria criteria,
      int offset,
      int limit,
      Instant now) {
    Condition filter = pageFilter(clientId, criteria, now);
    long total =
        tx.selectCount().from(BOOKINGS).where(filter).fetchOptional(0, Long.class).orElse(0L);
    var rows =
        tx.selectFrom(BOOKINGS)
            .where(filter)
            .orderBy(BOOKINGS.CREATED_AT.desc(), BOOKINGS.ID.asc())
            .offset(offset)
            .limit(limit)
            .fetch(BookingRepositoryImpl::toBooking);
    return new BookingPage(rows, total);
  }

  private static Condition pageFilter(UUID clientId, BookingSearchCriteria criteria, Instant now) {
    Condition filter = clientId == null ? DSL.trueCondition() : BOOKINGS.CLIENT_ID.eq(clientId);
    if (criteria.hotelId() != null) filter = filter.and(BOOKINGS.HOTEL_ID.eq(criteria.hotelId()));
    if (criteria.roomId() != null) filter = filter.and(BOOKINGS.ROOM_ID.eq(criteria.roomId()));
    return criteria.status() == null ? filter : filter.and(statusFilter(criteria.status(), now));
  }

  private static Condition statusFilter(BookingStatus status, Instant now) {
    return switch (status) {
      case PENDING ->
          BOOKINGS
              .STATUS
              .eq(edu.ukma.ssdm.teamspectrum.db.jooq.enums.BookingStatus.PENDING)
              .and(BookingAvailability.live(now));
      case APPROVED ->
          BOOKINGS.STATUS.eq(edu.ukma.ssdm.teamspectrum.db.jooq.enums.BookingStatus.APPROVED);
      case CANCELLED ->
          BOOKINGS
              .STATUS
              .eq(edu.ukma.ssdm.teamspectrum.db.jooq.enums.BookingStatus.CANCELLED)
              .or(BookingAvailability.expired(now));
    };
  }

  public List<InventoryIdentity> findDueRooms(DSLContext tx, int batchSize, Instant now) {
    return tx.selectDistinct(BOOKINGS.HOTEL_ID, BOOKINGS.ROOM_ID)
        .from(BOOKINGS)
        .where(BookingAvailability.expired(now))
        .orderBy(BOOKINGS.HOTEL_ID, BOOKINGS.ROOM_ID)
        .limit(batchSize)
        .fetch(row -> new InventoryIdentity(row.value1(), row.value2()));
  }

  public int expireRoom(DSLContext tx, UUID roomId, Instant now, int limit, String reason) {
    return tx.update(BOOKINGS)
        .set(BOOKINGS.STATUS, edu.ukma.ssdm.teamspectrum.db.jooq.enums.BookingStatus.CANCELLED)
        .set(BOOKINGS.CANCELLED_AT, BOOKINGS.EXPIRES_AT)
        .set(BOOKINGS.CANCELLATION_REASON, reason)
        .where(
            BOOKINGS.ID.in(
                tx.select(BOOKINGS.ID)
                    .from(BOOKINGS)
                    .where(BOOKINGS.ROOM_ID.eq(roomId))
                    .and(BookingAvailability.expired(now))
                    .orderBy(BOOKINGS.EXPIRES_AT, BOOKINGS.ID)
                    .limit(limit)))
        .execute();
  }

  private static BookingRecord toBooking(BookingsRecord row) {
    return new BookingRecord(
        row.getId(),
        row.getHotelId(),
        row.getRoomId(),
        row.getClientId(),
        row.getCheckIn(),
        row.getCheckOut(),
        BookingStatus.valueOf(row.getStatus().name()),
        instant(row.getCheckInAt()),
        instant(row.getCheckOutAt()),
        instant(row.getExpiresAt()),
        instant(row.getCreatedAt()),
        instant(row.getApprovedAt()),
        instant(row.getCancelledAt()),
        row.getCancellationReason(),
        row.getPricePerNight(),
        row.getCurrency(),
        row.getTotalPrice());
  }

  private static BookingsRecord toRow(BookingRecord booking) {
    var row = new BookingsRecord();
    row.setId(booking.id());
    row.setHotelId(booking.hotelId());
    row.setRoomId(booking.roomId());
    row.setClientId(booking.clientId());
    row.setCheckIn(booking.checkIn());
    row.setCheckOut(booking.checkOut());
    row.setStatus(
        edu.ukma.ssdm.teamspectrum.db.jooq.enums.BookingStatus.valueOf(booking.status().name()));
    row.setCheckInAt(timestamp(booking.checkInAt()));
    row.setCheckOutAt(timestamp(booking.checkOutAt()));
    row.setExpiresAt(timestampOrNull(booking.expiresAt()));
    row.setCreatedAt(timestamp(booking.createdAt()));
    row.setApprovedAt(timestampOrNull(booking.approvedAt()));
    row.setCancelledAt(timestampOrNull(booking.cancelledAt()));
    row.setCancellationReason(booking.cancellationReason());
    row.setPricePerNight(booking.pricePerNight());
    row.setCurrency(booking.currency());
    row.setTotalPrice(booking.totalPrice());
    return row;
  }

  private static Instant instant(OffsetDateTime value) {
    return value == null ? null : value.toInstant();
  }

  private static OffsetDateTime timestampOrNull(Instant value) {
    return value == null ? null : timestamp(value);
  }

  public record InventoryIdentity(UUID hotelId, UUID roomId) {}
}
