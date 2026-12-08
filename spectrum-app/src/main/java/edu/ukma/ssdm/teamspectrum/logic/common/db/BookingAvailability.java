/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.common.db;

import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Bookings.BOOKINGS;

import edu.ukma.ssdm.teamspectrum.db.jooq.enums.BookingStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.impl.DSL;

public final class BookingAvailability {
  private BookingAvailability() {}

  public static OffsetDateTime timestamp(Instant now) {
    return now.atOffset(ZoneOffset.UTC);
  }

  public static Condition live(Instant now) {
    return BOOKINGS
        .STATUS
        .eq(BookingStatus.APPROVED)
        .or(
            BOOKINGS
                .STATUS
                .eq(BookingStatus.PENDING)
                .and(BOOKINGS.EXPIRES_AT.isNull().or(BOOKINGS.EXPIRES_AT.gt(timestamp(now)))));
  }

  public static Condition expired(Instant now) {
    return BOOKINGS.STATUS.eq(BookingStatus.PENDING).and(BOOKINGS.EXPIRES_AT.le(timestamp(now)));
  }

  public static Condition blocking(
      Field<UUID> roomId, LocalDate checkIn, LocalDate checkOut, Instant now) {
    return DSL.exists(
        DSL.selectOne()
            .from(BOOKINGS)
            .where(BOOKINGS.ROOM_ID.eq(roomId))
            .and(BOOKINGS.CHECK_IN.lt(checkOut))
            .and(BOOKINGS.CHECK_OUT.gt(checkIn))
            .and(live(now)));
  }

  public static Condition blocking(
      UUID roomId, LocalDate checkIn, LocalDate checkOut, Instant now) {
    return blocking(DSL.val(roomId), checkIn, checkOut, now);
  }

  public static Condition currentOrFuture(Field<UUID> roomId, Instant now) {
    return DSL.exists(
        DSL.selectOne()
            .from(BOOKINGS)
            .where(BOOKINGS.ROOM_ID.eq(roomId))
            .and(BOOKINGS.CHECK_OUT_AT.gt(timestamp(now)))
            .and(live(now)));
  }

  public static Condition currentOrFuture(UUID roomId, Instant now) {
    return currentOrFuture(DSL.val(roomId), now);
  }
}
