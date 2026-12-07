/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

import java.time.LocalDate;
import java.util.UUID;

public record CreateBookingCommand(
    UUID hotelId, UUID roomId, LocalDate checkIn, LocalDate checkOut) {}
