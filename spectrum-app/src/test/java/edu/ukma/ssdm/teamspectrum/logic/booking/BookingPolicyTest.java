/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BookingPolicyTest {
  private static final UUID CLIENT = UUID.randomUUID();
  private static final UUID HOTEL = UUID.randomUUID();
  private static final UUID ROOM = UUID.randomUUID();
  private static final Instant NOW = Instant.parse("2030-03-01T00:00:00Z");

  @Test
  void factoryResolvesDstAndSnapshotsCalendarNightPriceAndPolicy() {
    var booking = create(NOW, LocalTime.of(15, 0), "America/New_York", 3600, true);
    assertEquals(Instant.parse("2030-03-10T19:00:00Z"), booking.checkInAt());
    assertEquals(Instant.parse("2030-03-11T15:00:00Z"), booking.checkOutAt());
    assertEquals(Instant.parse("2030-03-10T18:00:00Z"), booking.expiresAt());
    assertEquals(new BigDecimal("125.50"), booking.totalPrice());
    assertEquals(NOW, booking.createdAt());
    assertEquals("EUR", booking.currency());
  }

  @Test
  void exactCutoffIsExemptAndExactCheckInIsRejected() {
    var early = create(NOW, LocalTime.NOON, "UTC", 3600, true);
    var cutoff = early.expiresAt();
    assertEquals(
        cutoff, create(cutoff.minusNanos(1), LocalTime.NOON, "UTC", 3600, true).expiresAt());
    assertNull(create(cutoff, LocalTime.NOON, "UTC", 3600, true).expiresAt());
    assertTrue(
        BookingFactory.create(
                UUID.randomUUID(),
                CLIENT,
                command(),
                snapshot(LocalTime.NOON, "UTC", 3600, true),
                early.checkInAt())
            .isEmpty());
    assertTrue(
        BookingFactory.create(
                UUID.randomUUID(),
                CLIENT,
                command(),
                snapshot(LocalTime.NOON, "UTC", 3600, false),
                NOW)
            .isEmpty());
  }

  @Test
  void daylightSavingGapMovesCheckInForwardUsingZoneRules() {
    var booking = create(NOW, LocalTime.of(2, 30), "America/New_York", 3600, true);
    assertEquals(Instant.parse("2030-03-10T07:30:00Z"), booking.checkInAt());
  }

  @Test
  void effectiveExpirationIsExactAndUsesTheDeadline() {
    var pending = create(NOW, LocalTime.NOON, "UTC", 3600, true);
    assertSame(pending, BookingPolicy.effective(pending, pending.expiresAt().minusNanos(1)));
    var expired = BookingPolicy.effective(pending, pending.expiresAt());
    assertEquals(BookingStatus.CANCELLED, expired.status());
    assertEquals(pending.expiresAt(), expired.cancelledAt());
    assertEquals(BookingPolicy.EXPIRATION_REASON, expired.cancellationReason());
    assertEquals(BookingPolicy.Decision.CONFLICT, BookingPolicy.approval(expired));
    assertEquals(pending.pricePerNight(), expired.pricePerNight());
    assertEquals(pending.totalPrice(), expired.totalPrice());
  }

  @Test
  void approvalAndCancellationAreIdempotentAndAuthorizeBeforeReturningCancelledBooking() {
    var pending = create(NOW, LocalTime.NOON, "UTC", 3600, true);
    var owner = new BookingActor(CLIENT, false);
    var stranger = new BookingActor(UUID.randomUUID(), false);
    var worker = new BookingActor(UUID.randomUUID(), true);
    assertEquals(BookingPolicy.Decision.APPLY, BookingPolicy.approval(pending));
    var approved = BookingPolicy.approved(pending, NOW.plusSeconds(10));
    assertEquals(BookingPolicy.Decision.UNCHANGED, BookingPolicy.approval(approved));
    assertEquals(
        BookingPolicy.Decision.FORBIDDEN, BookingPolicy.cancellation(approved, stranger, NOW));
    assertEquals(
        BookingPolicy.Decision.APPLY,
        BookingPolicy.cancellation(approved, owner, approved.checkInAt().minusNanos(1)));
    assertEquals(
        BookingPolicy.Decision.CONFLICT,
        BookingPolicy.cancellation(approved, owner, approved.checkInAt()));
    assertEquals(
        BookingPolicy.Decision.APPLY,
        BookingPolicy.cancellation(approved, worker, approved.checkInAt()));
    var cancelled = BookingPolicy.cancelled(approved, NOW.plusSeconds(20), "changed plans");
    assertEquals(approved.approvedAt(), cancelled.approvedAt());
    assertEquals(
        BookingPolicy.Decision.UNCHANGED,
        BookingPolicy.cancellation(cancelled, owner, cancelled.checkInAt()));
    assertEquals(
        BookingPolicy.Decision.FORBIDDEN, BookingPolicy.cancellation(cancelled, stranger, NOW));
  }

  private static BookingRecord create(
      Instant now, LocalTime time, String zone, long expiration, boolean active) {
    return BookingFactory.create(
            UUID.randomUUID(), CLIENT, command(), snapshot(time, zone, expiration, active), now)
        .orElseThrow();
  }

  private static CreateBookingCommand command() {
    return new CreateBookingCommand(
        HOTEL, ROOM, LocalDate.parse("2030-03-10"), LocalDate.parse("2030-03-11"));
  }

  private static BookingFactory.InventorySnapshot snapshot(
      LocalTime time, String zone, long expiration, boolean active) {
    return new BookingFactory.InventorySnapshot(
        HOTEL,
        active,
        expiration,
        time,
        LocalTime.of(11, 0),
        zone,
        new BigDecimal("125.50"),
        "EUR");
  }
}
