/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.hotelsettings;

public sealed interface HotelBookingSettingsResult {
  record Success(HotelBookingSettings settings) implements HotelBookingSettingsResult {}

  record NotFound() implements HotelBookingSettingsResult {}

  record TemporarilyUnavailable() implements HotelBookingSettingsResult {}
}
