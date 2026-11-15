/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.hotelsettings;

import java.util.UUID;

public interface HotelBookingSettingsService {
  HotelBookingSettingsResult findByHotelId(UUID hotelId);

  HotelBookingSettingsResult update(UUID hotelId, HotelBookingSettings settings);
}
