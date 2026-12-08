/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

import java.time.Instant;
import java.util.UUID;

/** Pure lifecycle and visibility rules shared by persisted and effective booking views. */
public final class BookingPolicy {
  public static final String EXPIRATION_REASON = "PENDING_EXPIRED";

  private BookingPolicy() {}

  public enum Decision {
    APPLY,
    UNCHANGED,
    FORBIDDEN,
    CONFLICT
  }

  public static boolean visibleTo(BookingRecord booking, BookingActor actor) {
    return visibleTo(booking.clientId(), actor);
  }

  static boolean visibleTo(UUID clientId, BookingActor actor) {
    return actor.worker() || clientId.equals(actor.userId());
  }

  public static boolean expired(BookingRecord booking, Instant now) {
    return booking.status() == BookingStatus.PENDING
        && booking.expiresAt() != null
        && !now.isBefore(booking.expiresAt());
  }

  public static BookingRecord effective(BookingRecord booking, Instant now) {
    return expired(booking, now)
        ? cancelled(booking, booking.expiresAt(), EXPIRATION_REASON)
        : booking;
  }

  public static Decision approval(BookingRecord booking) {
    return switch (booking.status()) {
      case APPROVED -> Decision.UNCHANGED;
      case PENDING -> Decision.APPLY;
      case CANCELLED -> Decision.CONFLICT;
    };
  }

  public static Decision cancellation(BookingRecord booking, BookingActor actor, Instant now) {
    if (!visibleTo(booking, actor)) return Decision.FORBIDDEN;
    if (booking.status() == BookingStatus.CANCELLED) return Decision.UNCHANGED;
    if (!actor.worker() && !now.isBefore(booking.checkInAt())) return Decision.CONFLICT;
    return Decision.APPLY;
  }

  public static BookingRecord approved(BookingRecord booking, Instant now) {
    return changed(
        booking, BookingStatus.APPROVED, now, booking.cancelledAt(), booking.cancellationReason());
  }

  public static BookingRecord cancelled(BookingRecord booking, Instant now, String reason) {
    return changed(booking, BookingStatus.CANCELLED, booking.approvedAt(), now, reason);
  }

  private static BookingRecord changed(
      BookingRecord b,
      BookingStatus status,
      Instant approvedAt,
      Instant cancelledAt,
      String reason) {
    return new BookingRecord(
        b.id(),
        b.hotelId(),
        b.roomId(),
        b.clientId(),
        b.checkIn(),
        b.checkOut(),
        status,
        b.checkInAt(),
        b.checkOutAt(),
        b.expiresAt(),
        b.createdAt(),
        approvedAt,
        cancelledAt,
        reason,
        b.pricePerNight(),
        b.currency(),
        b.totalPrice());
  }
}
