/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.room;

import static edu.ukma.ssdm.teamspectrum.logic.currency.CatalogExchangeRates.CURRENCY;
import static java.util.Objects.requireNonNullElse;

import edu.ukma.ssdm.teamspectrum.logic.common.db.RetryingTransactions;
import edu.ukma.ssdm.teamspectrum.logic.currency.CatalogExchangeRates;
import edu.ukma.ssdm.teamspectrum.logic.currency.CurrencyFetchResult.CurrencyFetchSuccess;
import edu.ukma.ssdm.teamspectrum.logic.hotel.HotelRepositoryImpl;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.smallrye.common.annotation.Identifier;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.Clock;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.javamoney.moneta.Money;
import org.jooq.DSLContext;
import org.jooq.exception.DataAccessException;

@ApplicationScoped
public class RoomServiceImpl implements RoomService {
  private final RoomRepository repository;
  private final HotelRepositoryImpl hotels;
  private final RetryingTransactions transactions;
  private final Clock clock;
  private final CatalogExchangeRates exchangeRates;

  @Inject
  @SuppressFBWarnings(
      value = "EI_EXPOSE_REP2",
      justification = "CDI injects intentionally shared room and hotel repositories.")
  public RoomServiceImpl(
      RoomRepository repository,
      HotelRepositoryImpl hotels,
      @Identifier("roomTransactions") RetryingTransactions transactions,
      Clock clock,
      CatalogExchangeRates exchangeRates) {
    this.repository = repository;
    this.hotels = hotels;
    this.transactions = transactions;
    this.clock = clock;
    this.exchangeRates = exchangeRates;
  }

  private RoomMutationResult withCatalogRates(
      UUID hotelId, Money requestedPrice, Function<DSLContext, RoomMutationResult> operation) {
    Optional<Set<String>> existingCurrencies =
        transactions.execute(
            tx -> Optional.of(hotels.foreignRoomCurrencies(tx, hotelId)), Optional::empty);
    if (existingCurrencies.isEmpty()) {
      return new RoomMutationResult.TemporarilyUnavailable();
    }

    var currencies = new HashSet<>(existingCurrencies.orElseThrow());
    if (requestedPrice != null) {
      var currency = requestedPrice.getCurrency().getCurrencyCode();
      if (!CURRENCY.equals(currency)) {
        currencies.add(currency);
      }
    }
    if (!(exchangeRates.ratesFor(currencies) instanceof CurrencyFetchSuccess(var initialRates))) {
      return mutateRoom(hotelId, operation);
    }
    var rates = new HashMap<>(initialRates);
    while (true) {
      try {
        return mutateRoom(
            hotelId,
            tx -> {
              var missing = new HashSet<>(hotels.foreignRoomCurrencies(tx, hotelId));
              missing.removeAll(rates.keySet());
              if (!missing.isEmpty()) {
                throw new MissingCatalogRates(missing);
              }
              var result = operation.apply(tx);
              if (result instanceof RoomMutationResult.Success) {
                hotels.recalculateStartingPrice(tx, hotelId, rates);
              }
              return result;
            });
      } catch (MissingCatalogRates missing) {
        // A concurrent room write introduced a currency. Fetch it after releasing the hotel lock.
        if (!(exchangeRates.ratesFor(missing.currencies)
            instanceof CurrencyFetchSuccess(var additionalRates))) {
          return mutateRoom(hotelId, operation);
        }
        rates.putAll(additionalRates);
      }
    }
  }

  private RoomMutationResult mutateRoom(
      UUID hotelId, Function<DSLContext, RoomMutationResult> operation) {
    return transactions.execute(
        tx -> {
          if (!hotels.lockHotelForRoomMutation(tx, hotelId)) {
            return new RoomMutationResult.NotFound();
          }
          return operation.apply(tx);
        },
        RoomMutationResult.TemporarilyUnavailable::new);
  }

  private static final class MissingCatalogRates extends RuntimeException {
    private final Set<String> currencies;

    private MissingCatalogRates(Set<String> currencies) {
      this.currencies = Set.copyOf(currencies);
    }
  }

  @Override
  public RoomMutationResult create(UUID hotelId, CreateRoomCommand request) {
    return withCatalogRates(
        hotelId, request.pricePerNight(), tx -> createInTransaction(tx, hotelId, request));
  }

  private RoomMutationResult createInTransaction(
      DSLContext tx, UUID hotelId, CreateRoomCommand request) {
    var inserted = repository.insert(tx, hotelId, request);
    if (inserted.isEmpty()) {
      return new RoomMutationResult.RoomNumberConflict();
    }

    var room = inserted.orElseThrow();
    insertAmenities(tx, room, request.amenities());
    return new RoomMutationResult.Success(room.withAmenities(request.amenities()));
  }

  @Override
  public RoomMutationResult update(UUID hotelId, UUID roomId, UpdateRoomCommand request) {
    try {
      return withCatalogRates(
          hotelId,
          request.pricePerNight(),
          tx -> updateInTransaction(tx, hotelId, roomId, request));
    } catch (DataAccessException failure) {
      if ("23505".equals(failure.sqlState())) {
        return new RoomMutationResult.RoomNumberConflict();
      }
      throw failure;
    }
  }

  private RoomMutationResult updateInTransaction(
      DSLContext tx, UUID hotelId, UUID roomId, UpdateRoomCommand request) {
    var existing = repository.lockAndAdvanceBookingRevision(tx, hotelId, roomId);
    if (existing.isEmpty()) {
      return new RoomMutationResult.NotFound();
    }
    if (repository.hasCurrentOrFutureBooking(tx, roomId, clock.instant())) {
      return new RoomMutationResult.BookingConflict();
    }

    var room = existing.orElseThrow();
    var roomNumber = requireNonNullElse(request.roomNumber(), room.roomNumber());
    if (repository.roomNumberInUse(tx, hotelId, roomId, roomNumber)) {
      return new RoomMutationResult.RoomNumberConflict();
    }
    var updated =
        repository.update(
            tx,
            new RoomRecord(
                roomId,
                hotelId,
                roomNumber,
                requireNonNullElse(request.roomType(), room.roomType()),
                requireNonNullElse(request.pricePerNight(), room.pricePerNight()),
                requireNonNullElse(request.roomStatus(), room.roomStatus()),
                Set.of()));
    var amenities = request.amenities();
    if (amenities == null) {
      amenities = fetchAmenities(tx, roomId);
    } else {
      repository.deleteRoomAmenities(tx, roomId, hotelId);
      insertAmenities(tx, updated, amenities);
    }
    return new RoomMutationResult.Success(updated.withAmenities(amenities));
  }

  private void insertAmenities(DSLContext tx, RoomRecord room, Set<String> names) {
    if (!names.isEmpty()) {
      var ids = repository.upsertAmenities(tx, names);
      repository.insertRoomAmenities(tx, room.id(), room.hotelId(), ids);
    }
  }

  private Set<String> fetchAmenities(DSLContext tx, UUID roomId) {
    return repository.fetchAmenities(tx, List.of(roomId)).getOrDefault(roomId, Set.of());
  }

  @Override
  public RoomPage findPage(UUID hotelId, RoomSearchCriteria criteria) {
    int offset = Math.multiplyExact(criteria.page(), criteria.limit());
    return transactions.execute(tx -> findPageInTransaction(tx, hotelId, criteria, offset));
  }

  private RoomPage findPageInTransaction(
      DSLContext tx, UUID hotelId, RoomSearchCriteria criteria, int offset) {
    var now = clock.instant();
    long count = repository.countRooms(tx, hotelId, criteria, now);
    var rooms = repository.findRooms(tx, hotelId, criteria, offset, criteria.limit(), now);
    if (!rooms.isEmpty()) {
      var amenities = repository.fetchAmenities(tx, rooms.stream().map(RoomRecord::id).toList());
      rooms =
          rooms.stream()
              .map(room -> room.withAmenities(amenities.getOrDefault(room.id(), Set.of())))
              .toList();
    }
    Map<RoomType, Long> availableCounts = null;
    if (criteria.checkIn() != null) {
      availableCounts = new EnumMap<>(RoomType.class);
      availableCounts.putAll(repository.countRoomsByType(tx, hotelId, criteria, now));
      for (var type : RoomType.values()) {
        availableCounts.putIfAbsent(type, 0L);
      }
    }
    return new RoomPage(rooms, count, availableCounts);
  }

  @Override
  public Optional<RoomRecord> findById(UUID hotelId, UUID roomId) {
    return transactions.execute(
        tx ->
            repository
                .findById(tx, hotelId, roomId)
                .map(room -> room.withAmenities(fetchAmenities(tx, roomId))));
  }
}
