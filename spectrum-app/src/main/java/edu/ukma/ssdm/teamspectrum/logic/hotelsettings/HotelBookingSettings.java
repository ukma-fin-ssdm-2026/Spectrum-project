/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.hotelsettings;

import java.time.LocalTime;

public record HotelBookingSettings(
    long pendingBookingExpirationSeconds,
    LocalTime checkInTime,
    LocalTime checkOutTime,
    String timeZone) {}
