/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.hotel;

import edu.ukma.ssdm.teamspectrum.logic.currency.CatalogExchangeRates;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class HotelServiceImpl implements HotelService {
  private final HotelRepository repository;
  private final CatalogExchangeRates exchangeRates;

  @Inject
  @SuppressFBWarnings(
      value = "EI_EXPOSE_REP2",
      justification = "The repository is an intentionally shared injected dependency.")
  public HotelServiceImpl(HotelRepository repository, CatalogExchangeRates exchangeRates) {
    this.repository = repository;
    this.exchangeRates = exchangeRates;
  }

  @Override
  public HotelSearchPage search(HotelSearchCriteria criteria) {
    int offset = Math.multiplyExact(criteria.page(), criteria.limit());
    if (criteria.checkIn() != null
        && (criteria.minPrice() != null || criteria.maxPrice() != null)) {
      var rates = exchangeRates.ratesFor(repository.activeForeignRoomCurrencies());
      return repository.findPage(criteria, offset, criteria.limit(), rates);
    }
    return repository.findPage(criteria, offset, criteria.limit());
  }

  @Override
  public HotelMutationResult save(HotelRecord hotel) {
    var existing = repository.findByName(hotel.name());
    if (existing.isPresent()) {
      return new HotelMutationResult.NameConflict();
    }
    // A concurrent request with the same name may insert first; then the insert does nothing.
    return repository.add(hotel)
        ? new HotelMutationResult.Success(hotel)
        : new HotelMutationResult.NameConflict();
  }

  @Override
  public Optional<HotelRecord> findById(UUID id) {
    return repository.findById(id);
  }
}
