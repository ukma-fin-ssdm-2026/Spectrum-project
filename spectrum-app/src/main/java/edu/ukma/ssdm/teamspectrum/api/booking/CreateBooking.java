/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.booking;

import java.time.LocalDate;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(description = "Hotel, room and stay dates for a new booking")
public record CreateBooking(
    @Schema(required = true) UUID hotelId,
    @Schema(required = true) UUID roomId,
    @Schema(required = true) LocalDate checkIn,
    @Schema(required = true) LocalDate checkOut) {}
