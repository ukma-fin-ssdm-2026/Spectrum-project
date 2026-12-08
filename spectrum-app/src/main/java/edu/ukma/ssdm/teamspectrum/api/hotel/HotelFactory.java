/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.hotel;

import static edu.ukma.ssdm.teamspectrum.logic.currency.CatalogExchangeRates.CURRENCY;

import edu.ukma.ssdm.teamspectrum.logic.hotel.HotelRecord;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.Set;
import java.util.UUID;

@ApplicationScoped
public class HotelFactory {
  private final HotelAddressFactory addressFactory;

  @Inject
  public HotelFactory(HotelAddressFactory addressFactory) {
    this.addressFactory = addressFactory;
  }

  public HotelRecord create(CreateHotel request) {
    return new HotelRecord(
        UUID.randomUUID(),
        request.name(),
        addressFactory.create(request.address()),
        null,
        null,
        0,
        Set.of());
  }

  public Hotel create(HotelRecord hotel) {
    return new Hotel(
        hotel.id(),
        hotel.name(),
        addressFactory.create(hotel.address()),
        hotel.pictureUrl(),
        hotel.pricePerNight(),
        CURRENCY,
        hotel.rating(),
        hotel.amenities());
  }
}
