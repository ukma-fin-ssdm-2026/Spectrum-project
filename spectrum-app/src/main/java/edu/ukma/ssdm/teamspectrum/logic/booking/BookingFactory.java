/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

/** Creates a booking from values read under the inventory locks; no database or clock access. */
public final class BookingFactory {
  private BookingFactory() {}

  public record InventorySnapshot(
      UUID hotelId,
      boolean active,
      long expirationSeconds,
      LocalTime checkInTime,
      LocalTime checkOutTime,
      String timeZone,
      BigDecimal pricePerNight,
      String currency) {}

  public static Optional<BookingRecord> create(
      UUID bookingId,
      UUID clientId,
      CreateBookingCommand command,
      InventorySnapshot inventory,
      Instant now) {
    ZoneId zone = ZoneId.of(inventory.timeZone());
    Instant checkIn = command.checkIn().atTime(inventory.checkInTime()).atZone(zone).toInstant();
    if (!inventory.active() || !now.isBefore(checkIn)) return Optional.empty();
    Instant cutoff =
        Duration.ofSeconds(inventory.expirationSeconds()).compareTo(Duration.between(now, checkIn))
                < 0
            ? checkIn.minusSeconds(inventory.expirationSeconds())
            : null;
    return Optional.of(
        new BookingRecord(
            bookingId,
            inventory.hotelId(),
            command.roomId(),
            clientId,
            command.checkIn(),
            command.checkOut(),
            BookingStatus.PENDING,
            checkIn,
            command.checkOut().atTime(inventory.checkOutTime()).atZone(zone).toInstant(),
            cutoff,
            now,
            null,
            null,
            null,
            inventory.pricePerNight(),
            inventory.currency(),
            inventory
                .pricePerNight()
                .multiply(
                    BigDecimal.valueOf(
                        ChronoUnit.DAYS.between(command.checkIn(), command.checkOut())))));
  }
}
