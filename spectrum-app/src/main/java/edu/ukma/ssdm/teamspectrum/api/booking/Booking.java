/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.booking;

import edu.ukma.ssdm.teamspectrum.logic.booking.BookingRecord;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record Booking(
    UUID bookingId,
    UUID hotelId,
    UUID roomId,
    UUID clientId,
    LocalDate checkIn,
    LocalDate checkOut,
    String status,
    Instant checkInAt,
    Instant checkOutAt,
    Instant expiresAt,
    Instant createdAt,
    Instant approvedAt,
    Instant cancelledAt,
    String cancellationReason,
    BigDecimal pricePerNight,
    String currency,
    BigDecimal totalPrice) {
  static Booking from(BookingRecord record) {
    return new Booking(
        record.id(),
        record.hotelId(),
        record.roomId(),
        record.clientId(),
        record.checkIn(),
        record.checkOut(),
        record.status().name(),
        record.checkInAt(),
        record.checkOutAt(),
        record.expiresAt(),
        record.createdAt(),
        record.approvedAt(),
        record.cancelledAt(),
        record.cancellationReason(),
        record.pricePerNight(),
        record.currency(),
        record.totalPrice());
  }
}
