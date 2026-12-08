/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

import java.util.UUID;

public record BookingSearchCriteria(UUID hotelId, UUID roomId, BookingStatus status) {}
