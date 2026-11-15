/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record BookingRecord(
    UUID id,
    UUID hotelId,
    UUID roomId,
    UUID clientId,
    LocalDate checkIn,
    LocalDate checkOut,
    BookingStatus status,
    Instant checkInAt,
    Instant checkOutAt,
    Instant expiresAt,
    Instant createdAt,
    Instant approvedAt,
    Instant cancelledAt,
    String cancellationReason,
    BigDecimal pricePerNight,
    String currency,
    BigDecimal totalPrice) {}
