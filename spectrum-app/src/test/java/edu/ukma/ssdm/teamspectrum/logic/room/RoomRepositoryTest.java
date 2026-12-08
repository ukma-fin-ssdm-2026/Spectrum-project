/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.room;

import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Hotels.HOTELS;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.RoomAmenities.ROOM_AMENITIES;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Rooms.ROOMS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import edu.ukma.ssdm.teamspectrum.logic.common.SortOrder;
import edu.ukma.ssdm.teamspectrum.logic.common.repository.RepositoryTestProfile;
import edu.ukma.ssdm.teamspectrum.logic.hotel.HotelAddress;
import edu.ukma.ssdm.teamspectrum.logic.hotel.HotelRecord;
import edu.ukma.ssdm.teamspectrum.logic.hotel.HotelRepository;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.util.List;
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
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@QuarkusTest
@TestProfile(RepositoryTestProfile.class)
@Tag("integration")
class RoomRepositoryTest {
  private static final String ROOM_NUMBER_101 = "101";
  private static final String ROOM_NUMBER_102 = "102";
  private static final String ROOM_NUMBER_201 = "201";
  private static final String ROOM_NUMBER_301 = "301";
  private static final String AMENITY_POOL = "pool";
  private static final Set<String> WIFI_AMENITY = Set.of("wifi");
  private static final Set<String> WIFI_AND_POOL_AMENITIES = Set.of("wifi", AMENITY_POOL);
  private static final Set<String> POOL_AND_SAUNA_AMENITIES = Set.of(AMENITY_POOL, "sauna");
  private static final Set<String> NO_AMENITIES = Set.of();
  private static final BigDecimal PRICE_100 = BigDecimal.valueOf(100);
  private static final BigDecimal PRICE_125 = BigDecimal.valueOf(125);
  private static final BigDecimal PRICE_125_50 = new BigDecimal("125.50");
  private static final BigDecimal PRICE_150 = BigDecimal.valueOf(150);
  private static final BigDecimal PRICE_200 = BigDecimal.valueOf(200);
  private static final int FIRST_PAGE = 0;
  private static final int FIRST_ROOM_PER_PAGE = 1;
  private static final int PAGE_SIZE = 10;

  @Inject RoomService service;
  @Inject HotelRepository hotelRepository;
  @Inject DSLContext dsl;

  @BeforeEach
  @AfterEach
  void cleanUp() {
    dsl.deleteFrom(ROOM_AMENITIES).execute();
    dsl.deleteFrom(ROOMS).execute();
    dsl.deleteFrom(HOTELS).execute();
  }

  @Test
  void createRejectsUnknownAmenitiesWithoutInsertingRoomOrCatalogEntry() {
    var catalog = hotelRepository.listAmenities();
    var hotel = hotel();
    hotelRepository.add(hotel);
    var request =
        room(
            ROOM_NUMBER_101,
            RoomType.DOUBLE,
            PRICE_125_50,
            RoomStatus.ACTIVE,
            Set.of("wifi", "unknown-amenity"));

    assertInstanceOf(
        RoomMutationResult.UnknownAmenities.class, service.create(hotel.id(), request));
    assertTrue(service.findById(hotel.id(), request.roomId()).isEmpty());
    assertEquals(catalog, hotelRepository.listAmenities());
  }

  @Test
  void createReturnsInsertedRoom() {
    var hotel = hotel();
    var request =
        room(ROOM_NUMBER_101, RoomType.DOUBLE, PRICE_125_50, RoomStatus.ACTIVE, WIFI_AMENITY);
    hotelRepository.add(hotel);

    var result = service.create(hotel.id(), request);

    assertEquals(
        new RoomMutationResult.Success(expectedRoom(hotel.id(), request, WIFI_AMENITY)), result);
  }

  @Test
  void hotelPriceFollowsTheLowestActiveRoomRate() {
    var hotel = hotel(null);
    hotelRepository.add(hotel);
    assertNull(hotelRepository.findById(hotel.id()).orElseThrow().pricePerNight());

    var firstRoom =
        room(ROOM_NUMBER_101, RoomType.SINGLE, PRICE_150, RoomStatus.ACTIVE, NO_AMENITIES);
    assertInstanceOf(RoomMutationResult.Success.class, service.create(hotel.id(), firstRoom));
    assertEquals(PRICE_150, hotelRepository.findById(hotel.id()).orElseThrow().pricePerNight());

    var cheaperRoom =
        room(ROOM_NUMBER_102, RoomType.SINGLE, PRICE_125, RoomStatus.ACTIVE, NO_AMENITIES);
    assertInstanceOf(RoomMutationResult.Success.class, service.create(hotel.id(), cheaperRoom));
    assertEquals(PRICE_125, hotelRepository.findById(hotel.id()).orElseThrow().pricePerNight());

    var lowerPrice = new UpdateRoomCommand(null, null, Money.of(PRICE_100, "USD"), null, null);
    assertInstanceOf(
        RoomMutationResult.Success.class,
        service.update(hotel.id(), cheaperRoom.roomId(), lowerPrice));
    assertEquals(PRICE_100, hotelRepository.findById(hotel.id()).orElseThrow().pricePerNight());

    var higherPrice = new UpdateRoomCommand(null, null, Money.of(PRICE_200, "USD"), null, null);
    assertInstanceOf(
        RoomMutationResult.Success.class,
        service.update(hotel.id(), cheaperRoom.roomId(), higherPrice));
    assertEquals(PRICE_150, hotelRepository.findById(hotel.id()).orElseThrow().pricePerNight());

    var deactivate = new UpdateRoomCommand(null, null, null, RoomStatus.INACTIVE, null);
    assertInstanceOf(
        RoomMutationResult.Success.class,
        service.update(hotel.id(), firstRoom.roomId(), deactivate));
    assertEquals(PRICE_200, hotelRepository.findById(hotel.id()).orElseThrow().pricePerNight());
    assertInstanceOf(
        RoomMutationResult.Success.class,
        service.update(hotel.id(), cheaperRoom.roomId(), deactivate));
    assertNull(hotelRepository.findById(hotel.id()).orElseThrow().pricePerNight());

    var inactiveRoom =
        room(ROOM_NUMBER_201, RoomType.SINGLE, PRICE_100, RoomStatus.INACTIVE, NO_AMENITIES);
    assertInstanceOf(RoomMutationResult.Success.class, service.create(hotel.id(), inactiveRoom));
    assertNull(hotelRepository.findById(hotel.id()).orElseThrow().pricePerNight());
    var reactivate = new UpdateRoomCommand(null, null, null, RoomStatus.ACTIVE, null);
    assertInstanceOf(
        RoomMutationResult.Success.class,
        service.update(hotel.id(), inactiveRoom.roomId(), reactivate));
    assertEquals(PRICE_100, hotelRepository.findById(hotel.id()).orElseThrow().pricePerNight());
  }

  @Test
  void createReturnsRoomNumberConflictWhenNumberAlreadyExistsForHotel() {
    var hotel = hotel();
    hotelRepository.add(hotel);
    service.create(
        hotel.id(),
        room(ROOM_NUMBER_101, RoomType.SINGLE, PRICE_100, RoomStatus.ACTIVE, NO_AMENITIES));

    var result =
        service.create(
            hotel.id(),
            room(ROOM_NUMBER_101, RoomType.DOUBLE, PRICE_150, RoomStatus.INACTIVE, NO_AMENITIES));

    assertEquals(new RoomMutationResult.RoomNumberConflict(), result);
  }

  @Test
  void createReturnsNotFoundWhenHotelDoesNotExist() {
    var request =
        room(ROOM_NUMBER_101, RoomType.DOUBLE, PRICE_125_50, RoomStatus.ACTIVE, NO_AMENITIES);

    assertEquals(new RoomMutationResult.NotFound(), service.create(UUID.randomUUID(), request));
  }

  @Test
  void updateReturnsUpdatedRoomAndReplacesAmenities() {
    var hotel = hotel();
    hotelRepository.add(hotel);
    var original =
        room(ROOM_NUMBER_101, RoomType.SINGLE, PRICE_100, RoomStatus.ACTIVE, WIFI_AMENITY);
    service.create(hotel.id(), original);
    var update =
        new UpdateRoomCommand(
            ROOM_NUMBER_102,
            RoomType.SUITE,
            Money.of(new BigDecimal("250.75"), "EUR"),
            RoomStatus.INACTIVE,
            POOL_AND_SAUNA_AMENITIES);

    var result = service.update(hotel.id(), original.roomId(), update);

    var expected =
        new RoomRecord(
            original.roomId(),
            hotel.id(),
            ROOM_NUMBER_102,
            RoomType.SUITE,
            update.pricePerNight(),
            RoomStatus.INACTIVE,
            POOL_AND_SAUNA_AMENITIES);
    assertEquals(new RoomMutationResult.Success(expected), result);
  }

  @Test
  void updateRejectsUnknownAmenitiesWithoutChangingRoomOrCatalog() {
    var hotel = hotel();
    hotelRepository.add(hotel);
    var original =
        room(ROOM_NUMBER_101, RoomType.SINGLE, PRICE_100, RoomStatus.ACTIVE, WIFI_AMENITY);
    assertInstanceOf(RoomMutationResult.Success.class, service.create(hotel.id(), original));
    var catalog = hotelRepository.listAmenities();
    var update =
        new UpdateRoomCommand(
            ROOM_NUMBER_102, null, null, null, Set.of(AMENITY_POOL, "unknown-amenity"));

    assertInstanceOf(
        RoomMutationResult.UnknownAmenities.class,
        service.update(hotel.id(), original.roomId(), update));
    assertEquals(
        Optional.of(expectedRoom(hotel.id(), original, WIFI_AMENITY)),
        service.findById(hotel.id(), original.roomId()));
    assertEquals(catalog, hotelRepository.listAmenities());
  }

  @Test
  void updateReturnsNotFoundWhenRoomDoesNotExist() {
    var hotel = hotel();
    hotelRepository.add(hotel);

    var result =
        service.update(
            hotel.id(),
            UUID.randomUUID(),
            new UpdateRoomCommand(ROOM_NUMBER_101, null, null, null, null));

    assertEquals(new RoomMutationResult.NotFound(), result);
  }

  @Test
  void updateReturnsNotFoundWhenHotelDoesNotExist() {
    var result =
        service.update(
            UUID.randomUUID(),
            UUID.randomUUID(),
            new UpdateRoomCommand(ROOM_NUMBER_101, null, null, null, null));

    assertEquals(new RoomMutationResult.NotFound(), result);
  }

  @Test
  void updateReturnsRoomNumberConflictWhenAnotherRoomUsesRequestedNumber() {
    var hotel = hotel();
    hotelRepository.add(hotel);
    var first = room(ROOM_NUMBER_101, RoomType.SINGLE, PRICE_100, RoomStatus.ACTIVE, NO_AMENITIES);
    var second = room(ROOM_NUMBER_102, RoomType.DOUBLE, PRICE_150, RoomStatus.ACTIVE, NO_AMENITIES);
    service.create(hotel.id(), first);
    service.create(hotel.id(), second);

    var result =
        service.update(
            hotel.id(),
            second.roomId(),
            new UpdateRoomCommand(ROOM_NUMBER_101, null, null, null, null));

    assertEquals(new RoomMutationResult.RoomNumberConflict(), result);
  }

  @Test
  void findPageReturnsMatchingRoomsAndTotalCount() {
    var hotel = hotel();
    hotelRepository.add(hotel);
    var first =
        room(
            ROOM_NUMBER_101,
            RoomType.DOUBLE,
            PRICE_125,
            RoomStatus.ACTIVE,
            WIFI_AND_POOL_AMENITIES);
    var second =
        room(
            ROOM_NUMBER_102,
            RoomType.DOUBLE,
            PRICE_150,
            RoomStatus.ACTIVE,
            WIFI_AND_POOL_AMENITIES);
    var excluded =
        room("103", RoomType.SINGLE, PRICE_125, RoomStatus.ACTIVE, WIFI_AND_POOL_AMENITIES);
    service.create(hotel.id(), first);
    service.create(hotel.id(), second);
    service.create(hotel.id(), excluded);
    var criteria =
        new RoomSearchCriteria(
            RoomType.DOUBLE,
            RoomStatus.ACTIVE,
            null,
            null,
            PRICE_100,
            PRICE_200,
            WIFI_AND_POOL_AMENITIES,
            RoomSortBy.ROOM_NUMBER,
            SortOrder.ASC,
            FIRST_PAGE,
            FIRST_ROOM_PER_PAGE);

    var result = service.findPage(hotel.id(), criteria);

    assertEquals(
        new RoomPage(List.of(expectedRoom(hotel.id(), first, WIFI_AND_POOL_AMENITIES)), 2), result);
  }

  @ParameterizedTest
  @MethodSource("sortingCases")
  void findPageSortsByRequestedFieldAndOrder(
      RoomSortBy sortBy, SortOrder order, List<String> expectedRoomNumbers) {
    var hotel = hotel();
    hotelRepository.add(hotel);
    service.create(
        hotel.id(),
        room(
            ROOM_NUMBER_201,
            RoomType.DOUBLE,
            BigDecimal.valueOf(300),
            RoomStatus.ACTIVE,
            NO_AMENITIES));
    service.create(
        hotel.id(),
        room(ROOM_NUMBER_101, RoomType.SINGLE, PRICE_100, RoomStatus.ACTIVE, NO_AMENITIES));
    service.create(
        hotel.id(),
        room(ROOM_NUMBER_301, RoomType.SUITE, PRICE_200, RoomStatus.ACTIVE, NO_AMENITIES));

    var result = service.findPage(hotel.id(), criteria(sortBy, order));

    assertEquals(expectedRoomNumbers, result.items().stream().map(RoomRecord::roomNumber).toList());
  }

  private static Stream<Arguments> sortingCases() {
    return Stream.of(
        Arguments.of(
            RoomSortBy.ROOM_NUMBER,
            SortOrder.ASC,
            List.of(ROOM_NUMBER_101, ROOM_NUMBER_201, ROOM_NUMBER_301)),
        Arguments.of(
            RoomSortBy.ROOM_NUMBER,
            SortOrder.DESC,
            List.of(ROOM_NUMBER_301, ROOM_NUMBER_201, ROOM_NUMBER_101)),
        Arguments.of(
            RoomSortBy.PRICE_PER_NIGHT,
            SortOrder.ASC,
            List.of(ROOM_NUMBER_101, ROOM_NUMBER_301, ROOM_NUMBER_201)),
        Arguments.of(
            RoomSortBy.PRICE_PER_NIGHT,
            SortOrder.DESC,
            List.of(ROOM_NUMBER_201, ROOM_NUMBER_301, ROOM_NUMBER_101)));
  }

  @Test
  void findPageReturnsEmptyPageWhenNoRoomsMatch() {
    var hotel = hotel();
    hotelRepository.add(hotel);

    var result = service.findPage(hotel.id(), criteria());

    assertEquals(new RoomPage(List.of(), 0), result);
  }

  @Test
  void findByIdReturnsRoomWithAmenities() {
    var hotel = hotel();
    hotelRepository.add(hotel);
    var request =
        room(ROOM_NUMBER_101, RoomType.DOUBLE, PRICE_125_50, RoomStatus.ACTIVE, WIFI_AMENITY);
    service.create(hotel.id(), request);

    assertEquals(
        Optional.of(expectedRoom(hotel.id(), request, WIFI_AMENITY)),
        service.findById(hotel.id(), request.roomId()));
  }

  @Test
  void findByIdReturnsEmptyWhenRoomDoesNotExist() {
    assertTrue(service.findById(UUID.randomUUID(), UUID.randomUUID()).isEmpty());
  }

  private HotelRecord hotel() {
    return hotel(PRICE_100);
  }

  private HotelRecord hotel(BigDecimal pricePerNight) {
    return new HotelRecord(
        UUID.randomUUID(),
        "Hotel " + UUID.randomUUID(),
        new HotelAddress("Kyiv", "Podil", "Main Street", 1),
        null,
        pricePerNight,
        4.5,
        NO_AMENITIES);
  }

  private static CreateRoomCommand room(
      String number, RoomType type, BigDecimal price, RoomStatus status, Set<String> amenities) {
    return new CreateRoomCommand(
        UUID.randomUUID(), number, type, Money.of(price, "USD"), status, amenities);
  }

  private static RoomRecord expectedRoom(
      UUID hotelId, CreateRoomCommand request, Set<String> amenities) {
    return new RoomRecord(
        request.roomId(),
        hotelId,
        request.roomNumber(),
        request.roomType(),
        request.pricePerNight(),
        request.roomStatus(),
        amenities);
  }

  private static RoomSearchCriteria criteria() {
    return new RoomSearchCriteria(
        null, null, null, null, null, null, NO_AMENITIES, null, null, FIRST_PAGE, PAGE_SIZE);
  }

  private static RoomSearchCriteria criteria(RoomSortBy sortBy, SortOrder order) {
    return new RoomSearchCriteria(
        null, null, null, null, null, null, NO_AMENITIES, sortBy, order, FIRST_PAGE, PAGE_SIZE);
  }
}
