/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.hotel;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface HotelRepository {
  List<HotelRecord> search(HotelSearchCriteria criteria, int offset, int limit);

  long count(HotelSearchCriteria criteria);

  default HotelSearchPage findPage(HotelSearchCriteria criteria, int offset, int limit) {
    return findPage(criteria, offset, limit, Map.of());
  }

  HotelSearchPage findPage(
      HotelSearchCriteria criteria, int offset, int limit, Map<String, BigDecimal> rates);

  Set<String> activeForeignRoomCurrencies();

  List<String> listAmenities();

  Optional<HotelRecord> findById(UUID id);

  Optional<HotelRecord> findByName(String name);

  boolean add(HotelRecord hotel);
}
