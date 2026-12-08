/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.hotelsettings;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.UUID;

@ApplicationScoped
public class HotelBookingSettingsServiceImpl implements HotelBookingSettingsService {
  private final HotelBookingSettingsRepository repository;

  @Inject
  public HotelBookingSettingsServiceImpl(HotelBookingSettingsRepository repository) {
    this.repository = repository;
  }

  public HotelBookingSettingsResult findByHotelId(UUID hotelId) {
    return repository.findByHotelId(hotelId);
  }

  public HotelBookingSettingsResult update(UUID hotelId, HotelBookingSettings settings) {
    return repository.update(hotelId, settings);
  }
}
