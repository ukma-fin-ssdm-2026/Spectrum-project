/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.hotel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

@Tag("unit")
class HotelServiceImplTest {
  private HotelRepository repository;
  private HotelServiceImpl service;

  @BeforeEach
  void setUp() {
    repository = Mockito.mock(HotelRepository.class);
    service =
        new HotelServiceImpl(
            repository,
            Mockito.mock(edu.ukma.ssdm.teamspectrum.logic.currency.CatalogExchangeRates.class));
  }

  @Test
  void searchRequestsTheRequestedPageFromRepository() {
    var criteria = criteria(new BigDecimal("100"), 4.0, 5.0, Set.of("wifi"), 2, 5);
    service.search(criteria);
    verify(repository).findPage(criteria, 10, 5);
  }

  @Test
  void searchReadsTotalMatchingCountFromRepository() {
    var criteria = criteria(null, null, null, Set.of(), 0, 10);
    when(repository.findPage(criteria, 0, 10)).thenReturn(new HotelSearchPage(List.of(), 7L));
    var result = service.search(criteria);
    assertEquals(7, result.totalItems());
  }

  @Test
  void saveAddsAndReturnsSuccessWhenNameIsAvailable() {
    var hotel = mkHotel("Spectrum Hotel");
    when(repository.findByName(hotel.name())).thenReturn(java.util.Optional.empty());
    when(repository.add(hotel)).thenReturn(true);

    var result = service.save(hotel);

    assertEquals(new HotelMutationResult.Success(hotel), result);
    verify(repository).add(hotel);
  }

  // A concurrent request with the same name can insert between the lookup and the insert; the
  // insert then does nothing, and the client must not be told that the hotel was created.
  @Test
  void saveReturnsNameConflictWhenTheInsertDoesNothing() {
    var hotel = mkHotel("Spectrum Hotel");
    when(repository.findByName(hotel.name())).thenReturn(java.util.Optional.empty());
    when(repository.add(hotel)).thenReturn(false);

    assertEquals(new HotelMutationResult.NameConflict(), service.save(hotel));
  }

  @Test
  void saveReturnsNameConflictAndDoesNotAddHotelWhenNameAlreadyExists() {
    var hotel = mkHotel("Spectrum Hotel");
    when(repository.findByName(hotel.name())).thenReturn(java.util.Optional.of(hotel));

    assertEquals(new HotelMutationResult.NameConflict(), service.save(hotel));

    verify(repository, never()).add(hotel);
  }

  private static HotelRecord mkHotel(String name) {
    return new HotelRecord(
        null,
        name,
        new HotelAddress("Kyiv", null, "Main Street", 1),
        null,
        BigDecimal.TEN,
        4.5,
        Set.of("wifi"));
  }

  private static HotelSearchCriteria criteria(
      BigDecimal minPrice,
      Double minRating,
      Double maxRating,
      Set<String> amenities,
      int page,
      int limit) {
    return new HotelSearchCriteria(
        null, null, null, minPrice, null, minRating, maxRating, amenities, page, limit);
  }
}
