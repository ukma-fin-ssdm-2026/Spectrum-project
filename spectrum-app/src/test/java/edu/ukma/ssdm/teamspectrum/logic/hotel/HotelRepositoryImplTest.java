/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.hotel;

import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Amenities.AMENITIES;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Hotels.HOTELS;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.RoomAmenities.ROOM_AMENITIES;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Rooms.ROOMS;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import edu.ukma.ssdm.teamspectrum.logic.common.SortOrder;
import edu.ukma.ssdm.teamspectrum.logic.common.repository.RepositoryTestProfile;
import edu.ukma.ssdm.teamspectrum.logic.currency.ExchangeRateClient;
import edu.ukma.ssdm.teamspectrum.logic.currency.ExchangeRateException;
import edu.ukma.ssdm.teamspectrum.logic.room.CreateRoomCommand;
import edu.ukma.ssdm.teamspectrum.logic.room.RoomMutationResult;
import edu.ukma.ssdm.teamspectrum.logic.room.RoomService;
import edu.ukma.ssdm.teamspectrum.logic.room.RoomStatus;
import edu.ukma.ssdm.teamspectrum.logic.room.RoomType;
import edu.ukma.ssdm.teamspectrum.logic.room.UpdateRoomCommand;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.javamoney.moneta.Money;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

@QuarkusTest
@TestProfile(RepositoryTestProfile.class)
@Tag("integration")
class HotelRepositoryImplTest {
  @Inject HotelRepository repository;
  @Inject HotelService hotelService;
  @Inject RoomService roomService;
  @Inject DSLContext dsl;
  @InjectMock ExchangeRateClient exchangeRates;

  @BeforeEach
  void setUp() {
    cleanUp();
    dsl.insertInto(AMENITIES, AMENITIES.NAME).values("wifi").values("pool").execute();
  }

  @AfterEach
  void cleanUp() {
    dsl.deleteFrom(ROOM_AMENITIES).execute();
    dsl.deleteFrom(ROOMS).execute();
    dsl.deleteFrom(HOTELS).execute();
    dsl.deleteFrom(AMENITIES).execute();
  }

  @Test
  void getAmenitiesReturnsEntireCatalogInNameOrder() {
    given()
        .get("/v1/api/hotels/amenities")
        .then()
        .statusCode(200)
        .body("items", is(List.of("pool", "wifi")));
  }

  @Test
  void findByIdReturnsEmptyWhenHotelDoesNotExist() {
    assertEquals(Optional.empty(), repository.findById(UUID.randomUUID()));
  }

  @Test
  void addAndFindById() {
    HotelRecord hotel =
        hotel("Spectrum Hotel", "Kyiv", "Podil", 120, 4.7, Set.of("hotel-only amenity"));

    repository.add(hotel);
    addRoom(hotel, "101", Set.of("wifi", "pool"));

    assertEquals(
        Optional.of(withAmenities(hotel, Set.of("wifi", "pool"))), repository.findById(hotel.id()));
  }

  @Test
  void addExistingReturnsFalse() {
    HotelRecord hotel =
        hotel("Spectrum Hotel", "Kyiv", "Podil", 120, 4.7, Set.of("hotel-only amenity"));

    var actualCreated = repository.add(hotel);
    var actualAlreadyExists = repository.add(hotel);

    assertTrue(actualCreated);
    assertFalse(actualAlreadyExists);
  }

  @Test
  void findByName() {
    HotelRecord hotel =
        hotel("Spectrum Hotel", "Kyiv", "Podil", 120, 4.7, Set.of("hotel-only amenity"));
    repository.add(hotel);
    addRoom(hotel, "101", Set.of("wifi"));

    assertEquals(
        Optional.of(withAmenities(hotel, Set.of("wifi"))),
        repository.findByName(" SpEctrum HotEl "));
  }

  @Test
  void findByNameReturnsEmptyForNullOrUnknownName() {
    repository.add(hotel("Spectrum Hotel", "Kyiv", "Podil", 120, 4.7, Set.of()));

    assertTrue(repository.findByName(null).isEmpty());
    assertTrue(repository.findByName("Unknown Hotel").isEmpty());
  }

  @Test
  void searchFiltersByLocationPriceRatingAndAllRequestedAmenities() {
    HotelRecord matching = hotel("Matching", "Kyiv", "Podil", 120, 4.7, Set.of("wifi", "pool"));
    HotelRecord wrongLocation =
        hotel("Wrong location", "Lviv", "Center", 120, 4.7, Set.of("wifi", "pool"));
    HotelRecord tooCheap = hotel("Too cheap", "Kyiv", "Podil", 80, 4.7, Set.of("wifi", "pool"));
    HotelRecord lowRated = hotel("Low rated", "Kyiv", "Podil", 120, 3.2, Set.of("wifi", "pool"));
    HotelRecord missingAmenity =
        hotel("Missing amenity", "Kyiv", "Podil", 120, 4.7, Set.of("wifi"));
    repository.add(matching);
    repository.add(wrongLocation);
    repository.add(tooCheap);
    repository.add(lowRated);
    repository.add(missingAmenity);
    addRoom(matching, "101", Set.of("wifi", "pool"));
    addRoom(wrongLocation, "101", Set.of("wifi", "pool"));
    addRoom(tooCheap, "101", Set.of("wifi", "pool"));
    addRoom(lowRated, "101", Set.of("wifi", "pool"));
    addRoom(missingAmenity, "101", Set.of("wifi"));
    HotelSearchCriteria criteria =
        criteria(
            " KYIV ",
            new BigDecimal("100"),
            new BigDecimal("150"),
            4.0,
            5.0,
            Set.of("wifi", "pool"));

    assertEquals(List.of(matching), repository.search(criteria, 0, 10));
    assertEquals(1, repository.count(criteria));
  }

  @Test
  void searchAppliesOffsetAndLimit() {
    HotelRecord first = hotel("First", "Kyiv", "Podil", 100, 3.0, Set.of());
    HotelRecord second = hotel("Second", "Kyiv", "Podil", 110, 4.0, Set.of());
    HotelRecord third = hotel("Third", "Kyiv", "Podil", 120, 5.0, Set.of());
    repository.add(first);
    repository.add(second);
    repository.add(third);
    addRoom(first, "101", Set.of());
    addRoom(second, "101", Set.of());
    addRoom(third, "101", Set.of());
    HotelSearchCriteria criteria =
        new HotelSearchCriteria(
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            Set.of(),
            0,
            10,
            HotelSortBy.PRICE_PER_NIGHT,
            SortOrder.ASC);

    assertEquals(List.of(second), repository.search(criteria, 1, 1));
  }

  @ParameterizedTest
  @MethodSource("sortingCases")
  void searchSortsByRequestedFieldAndOrder(HotelSortBy sortBy, SortOrder order) {
    // TP-16: price order and rating order differ, so sorting by the wrong field fails the test
    HotelRecord low = hotel("Low price, high rating", "Kyiv", "Podil", 100, 5.0, Set.of());
    HotelRecord high = hotel("High price, low rating", "Kyiv", "Podil", 200, 3.0, Set.of());

    repository.add(low);
    repository.add(high);
    addRoom(low, "101", Set.of());
    addRoom(high, "101", Set.of());

    Comparator<HotelRecord> comparator =
        switch (sortBy) {
          case RATING -> Comparator.comparingDouble(HotelRecord::rating);
          case PRICE_PER_NIGHT -> Comparator.comparing(HotelRecord::pricePerNight);
        };

    comparator =
        switch (order) {
          case DESC -> comparator.reversed();
          case ASC -> comparator;
        };

    List<String> expected = Stream.of(low, high).sorted(comparator).map(HotelRecord::name).toList();

    var actual =
        repository.search(sortedCriteria(sortBy, order), 0, 10).stream()
            .map(HotelRecord::name)
            .toList();

    assertEquals(expected, actual);
  }

  @Test
  void hotelLookupsKeepStoredPricesAndRoomWritesRefreshOnlyTheirHotel() {
    var hotel = hotel("First hotel", "Kyiv", "Podil", 100, 4.0, Set.of());
    var otherHotel = hotel("Second hotel", "Kyiv", "Podil", 200, 4.0, Set.of());
    repository.add(hotel);
    repository.add(otherHotel);
    addRoom(hotel, "101", Set.of());
    addRoom(otherHotel, "101", Set.of());
    var storedPrice = BigDecimal.valueOf(101);
    dsl.update(HOTELS)
        .set(HOTELS.PRICE_PER_NIGHT, storedPrice)
        .where(HOTELS.ID.in(hotel.id(), otherHotel.id()))
        .execute();

    given()
        .get("/v1/api/hotels/{hotelId}", hotel.id())
        .then()
        .statusCode(200)
        .body("pricePerNight", is(101));
    var checkIn = LocalDate.now().plusDays(1);
    given()
        .queryParam("checkIn", checkIn.toString())
        .queryParam("checkOut", checkIn.plusDays(1).toString())
        .queryParam("maxPrice", 100)
        .get("/v1/api/hotels")
        .then()
        .statusCode(200)
        .body("totalItems", is(1))
        .body("items[0].pricePerNight", is(101));
    assertEquals(
        Map.of(hotel.id(), storedPrice, otherHotel.id(), storedPrice),
        dsl.select(HOTELS.ID, HOTELS.PRICE_PER_NIGHT)
            .from(HOTELS)
            .fetchMap(HOTELS.ID, HOTELS.PRICE_PER_NIGHT));
    assertEquals(
        List.of(BigDecimal.valueOf(100), BigDecimal.valueOf(200)),
        dsl.select(ROOMS.PRICE_PER_NIGHT)
            .from(ROOMS)
            .orderBy(ROOMS.PRICE_PER_NIGHT)
            .fetch(ROOMS.PRICE_PER_NIGHT));

    var newRoom =
        new CreateRoomCommand(
            UUID.randomUUID(),
            "102",
            RoomType.DOUBLE,
            Money.of(90, "USD"),
            RoomStatus.ACTIVE,
            Set.of());
    assertInstanceOf(RoomMutationResult.Success.class, roomService.create(hotel.id(), newRoom));
    assertEquals(
        Map.of(hotel.id(), BigDecimal.valueOf(90), otherHotel.id(), storedPrice),
        dsl.select(HOTELS.ID, HOTELS.PRICE_PER_NIGHT)
            .from(HOTELS)
            .fetchMap(HOTELS.ID, HOTELS.PRICE_PER_NIGHT));

    var update = new UpdateRoomCommand(null, null, Money.of(110, "USD"), null, null);
    assertInstanceOf(
        RoomMutationResult.Success.class, roomService.update(hotel.id(), newRoom.roomId(), update));
    assertEquals(
        Map.of(hotel.id(), BigDecimal.valueOf(100), otherHotel.id(), storedPrice),
        dsl.select(HOTELS.ID, HOTELS.PRICE_PER_NIGHT)
            .from(HOTELS)
            .fetchMap(HOTELS.ID, HOTELS.PRICE_PER_NIGHT));
  }

  @Test
  void convertsRoomRatesForHotelPricesAndFiltersAfterCurrencyChange() {
    var eur = Currency.getInstance("EUR");
    var usd = Currency.getInstance("USD");
    when(exchangeRates.fetchRates(eur, Set.of(usd)))
        .thenReturn(Map.of(usd, new BigDecimal("1.25")));
    var hotel = hotel("Mixed rates", "Kyiv", "Podil", 100, 4.0, Set.of());
    repository.add(hotel);
    addRoom(hotel, "101", Set.of());
    var foreignRoom =
        new CreateRoomCommand(
            UUID.randomUUID(),
            "102",
            RoomType.DOUBLE,
            Money.of(90, "EUR"),
            RoomStatus.ACTIVE,
            Set.of());
    assertInstanceOf(RoomMutationResult.Success.class, roomService.create(hotel.id(), foreignRoom));
    assertEquals(
        0,
        repository
            .findById(hotel.id())
            .orElseThrow()
            .pricePerNight()
            .compareTo(BigDecimal.valueOf(100)));

    var maximum = BigDecimal.valueOf(95);
    var withoutDates = criteria(null, null, maximum, null, null, Set.of());
    var checkIn = LocalDate.now().plusDays(1);
    var withDates =
        new HotelSearchCriteria(
            null, checkIn, checkIn.plusDays(1), null, maximum, null, null, Set.of(), 0, 10);
    assertEquals(0, repository.count(withoutDates));
    assertEquals(0, hotelService.search(withDates).totalItems());
    var withinConvertedRate =
        new HotelSearchCriteria(
            null,
            checkIn,
            checkIn.plusDays(1),
            BigDecimal.valueOf(110),
            BigDecimal.valueOf(115),
            null,
            null,
            Set.of(),
            0,
            10);
    assertEquals(1, hotelService.search(withinConvertedRate).totalItems());

    var newRate = new UpdateRoomCommand(null, null, Money.of(90, "USD"), null, null);
    var updated =
        assertInstanceOf(
            RoomMutationResult.Success.class,
            roomService.update(hotel.id(), foreignRoom.roomId(), newRate));
    assertEquals("USD", updated.room().pricePerNight().getCurrency().getCurrencyCode());
    assertEquals(
        0,
        repository
            .findByName(hotel.name())
            .orElseThrow()
            .pricePerNight()
            .compareTo(BigDecimal.valueOf(90)));
    assertEquals(1, repository.count(withoutDates));
    assertEquals(1, hotelService.search(withDates).totalItems());
    assertEquals(
        0,
        dsl.select(HOTELS.PRICE_PER_NIGHT)
            .from(HOTELS)
            .where(HOTELS.ID.eq(hotel.id()))
            .fetchSingle(HOTELS.PRICE_PER_NIGHT)
            .compareTo(BigDecimal.valueOf(90)));
    verify(exchangeRates).fetchRates(eur, Set.of(usd));
  }

  @Test
  void preservesHotelPriceAndIgnoresDatedSearchPriceBoundsWhenRatesAreUnavailable() {
    when(exchangeRates.fetchRates(Currency.getInstance("GBP"), Set.of(Currency.getInstance("USD"))))
        .thenThrow(new ExchangeRateException("Unavailable"));
    var hotel = hotel("Unknown minimum", "Kyiv", "Podil", 100, 4.0, Set.of());
    repository.add(hotel);
    addRoom(hotel, "101", Set.of());
    var unquotedRoom =
        new CreateRoomCommand(
            UUID.randomUUID(),
            "102",
            RoomType.DOUBLE,
            Money.of(90, "GBP"),
            RoomStatus.ACTIVE,
            Set.of());
    assertInstanceOf(
        RoomMutationResult.Success.class, roomService.create(hotel.id(), unquotedRoom));
    assertEquals(
        0,
        repository
            .findById(hotel.id())
            .orElseThrow()
            .pricePerNight()
            .compareTo(BigDecimal.valueOf(100)));

    var checkIn = LocalDate.now().plusDays(1);
    var priceBounds =
        new HotelSearchCriteria(
            "Kyiv",
            checkIn,
            checkIn.plusDays(1),
            BigDecimal.valueOf(120),
            BigDecimal.valueOf(150),
            null,
            null,
            Set.of(),
            0,
            10);
    assertEquals(1, hotelService.search(priceBounds).totalItems());

    var newPrice = Money.of(80, "GBP");
    var update = new UpdateRoomCommand(null, null, newPrice, null, null);
    var updated =
        assertInstanceOf(
            RoomMutationResult.Success.class,
            roomService.update(hotel.id(), unquotedRoom.roomId(), update));
    assertEquals(newPrice, updated.room().pricePerNight());
    assertEquals(
        0,
        repository
            .findById(hotel.id())
            .orElseThrow()
            .pricePerNight()
            .compareTo(BigDecimal.valueOf(100)));

    verify(exchangeRates, times(3))
        .fetchRates(Currency.getInstance("GBP"), Set.of(Currency.getInstance("USD")));
  }

  private static Stream<org.junit.jupiter.params.provider.Arguments> sortingCases() {
    return Stream.of(
        org.junit.jupiter.params.provider.Arguments.of(HotelSortBy.PRICE_PER_NIGHT, SortOrder.ASC),
        org.junit.jupiter.params.provider.Arguments.of(HotelSortBy.PRICE_PER_NIGHT, SortOrder.DESC),
        org.junit.jupiter.params.provider.Arguments.of(HotelSortBy.RATING, SortOrder.ASC),
        org.junit.jupiter.params.provider.Arguments.of(HotelSortBy.RATING, SortOrder.DESC));
  }

  @Test
  void countReturnsZeroWhenNoHotelsMatch() {
    assertEquals(0, repository.count(criteria("Kyiv", null, null, null, null, Set.of())));
  }

  private static HotelSearchCriteria criteria(
      String location,
      BigDecimal minPrice,
      BigDecimal maxPrice,
      Double minRating,
      Double maxRating,
      Set<String> amenities) {
    return new HotelSearchCriteria(
        location, null, null, minPrice, maxPrice, minRating, maxRating, amenities, 0, 10);
  }

  private static HotelSearchCriteria sortedCriteria(HotelSortBy sortBy, SortOrder order) {
    return new HotelSearchCriteria(
        null, null, null, null, null, null, null, Set.of(), 0, 10, sortBy, order);
  }

  private static HotelRecord hotel(
      String name, String city, String district, int price, double rating, Set<String> amenities) {
    return new HotelRecord(
        UUID.randomUUID(),
        name,
        new HotelAddress(city, district, "Main Street", 1),
        "https://example.com/hotel.jpg",
        BigDecimal.valueOf(price),
        rating,
        amenities);
  }

  private void addRoom(HotelRecord hotel, String roomNumber, Set<String> amenities) {
    roomService.create(
        hotel.id(),
        new CreateRoomCommand(
            UUID.randomUUID(),
            roomNumber,
            RoomType.DOUBLE,
            Money.of(hotel.pricePerNight(), "USD"),
            RoomStatus.ACTIVE,
            amenities));
  }

  private static HotelRecord withAmenities(HotelRecord hotel, Set<String> amenities) {
    return new HotelRecord(
        hotel.id(),
        hotel.name(),
        hotel.address(),
        hotel.pictureUrl(),
        hotel.pricePerNight(),
        hotel.rating(),
        amenities);
  }
}
