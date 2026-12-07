/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.hotel;

import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Amenities.AMENITIES;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Hotels.HOTELS;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.RoomAmenities.ROOM_AMENITIES;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Rooms.ROOMS;
import static org.junit.jupiter.api.Assertions.assertEquals;

import edu.ukma.ssdm.teamspectrum.logic.common.repository.RepositoryTestProfile;
import edu.ukma.ssdm.teamspectrum.logic.room.CreateRoomCommand;
import edu.ukma.ssdm.teamspectrum.logic.room.RoomMutationResult;
import edu.ukma.ssdm.teamspectrum.logic.room.RoomRecord;
import edu.ukma.ssdm.teamspectrum.logic.room.RoomRepository;
import edu.ukma.ssdm.teamspectrum.logic.room.RoomStatus;
import edu.ukma.ssdm.teamspectrum.logic.room.RoomType;
import edu.ukma.ssdm.teamspectrum.logic.room.UpdateRoomCommand;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;
import org.javamoney.moneta.Money;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The price per night of a hotel is the lowest price of its active rooms in UAH ("price from"),
 * kept up to date by the database whenever a room is added, changed or deleted.
 */
@QuarkusTest
@TestProfile(RepositoryTestProfile.class)
@Tag("integration")
class HotelPriceFromRoomsTest {
  @Inject RoomRepository rooms;
  @Inject HotelRepository hotels;
  @Inject DSLContext dsl;

  @BeforeEach
  @AfterEach
  void cleanUp() {
    dsl.deleteFrom(ROOM_AMENITIES).execute();
    dsl.deleteFrom(ROOMS).execute();
    dsl.deleteFrom(HOTELS).execute();
    dsl.deleteFrom(AMENITIES).execute();
  }

  @Test
  void hotelPriceIsTheLowestPriceOfItsActiveRoomsInUah() {
    var hotel = newHotel();
    addRoom(hotel, "101", "900", "UAH", RoomStatus.ACTIVE);
    addRoom(hotel, "102", "700", "UAH", RoomStatus.INACTIVE);
    addRoom(hotel, "103", "20", "USD", RoomStatus.ACTIVE);
    addRoom(hotel, "104", "1200", "UAH", RoomStatus.ACTIVE);

    assertEquals(0, new BigDecimal("900").compareTo(priceOf(hotel)));
  }

  @Test
  void hotelPriceFollowsRoomPriceAndStatusChanges() {
    var hotel = newHotel();
    var room = addRoom(hotel, "101", "900", "UAH", RoomStatus.ACTIVE);
    addRoom(hotel, "102", "1100", "UAH", RoomStatus.ACTIVE);

    update(hotel, room, new UpdateRoomCommand(null, null, Money.of(800, "UAH"), null, null));
    assertEquals(0, new BigDecimal("800").compareTo(priceOf(hotel)));

    update(hotel, room, new UpdateRoomCommand(null, null, null, RoomStatus.INACTIVE, null));
    assertEquals(0, new BigDecimal("1100").compareTo(priceOf(hotel)));
  }

  @Test
  void hotelPriceIsZeroWhenItHasNoActiveRoomInUah() {
    var hotel = newHotel();
    addRoom(hotel, "101", "900", "UAH", RoomStatus.ACTIVE);

    dsl.deleteFrom(ROOM_AMENITIES).execute();
    dsl.deleteFrom(ROOMS).execute();

    assertEquals(0, BigDecimal.ZERO.compareTo(priceOf(hotel)));
  }

  @Test
  void searchFiltersHotelsByTheirRoomPrice() {
    var cheap = newHotel();
    addRoom(cheap, "101", "500", "UAH", RoomStatus.ACTIVE);
    var expensive = newHotel();
    addRoom(expensive, "101", "3000", "UAH", RoomStatus.ACTIVE);

    var criteria =
        new HotelSearchCriteria(
            null,
            null,
            null,
            new BigDecimal("1000"),
            new BigDecimal("5000"),
            null,
            null,
            Set.of(),
            0,
            10,
            HotelSortBy.PRICE_PER_NIGHT,
            edu.ukma.ssdm.teamspectrum.logic.common.SortOrder.ASC);
    var found = hotels.search(criteria, 0, 10);

    assertEquals(1, found.size());
    assertEquals(expensive.id(), found.getFirst().id());
  }

  private HotelRecord newHotel() {
    var hotel =
        new HotelRecord(
            UUID.randomUUID(),
            "Hotel " + UUID.randomUUID(),
            new HotelAddress("Kyiv", "Podil", "Main Street", 1),
            null,
            BigDecimal.ZERO,
            0,
            Set.of());
    hotels.add(hotel);
    return hotel;
  }

  private RoomRecord addRoom(
      HotelRecord hotel, String number, String price, String currency, RoomStatus status) {
    var command =
        new CreateRoomCommand(
            UUID.randomUUID(),
            number,
            RoomType.DOUBLE,
            Money.of(new BigDecimal(price), currency),
            status,
            Set.of());
    var result = rooms.create(hotel.id(), command);
    return ((RoomMutationResult.Success) result).room();
  }

  private void update(HotelRecord hotel, RoomRecord room, UpdateRoomCommand command) {
    rooms.update(hotel.id(), room.id(), command);
  }

  private BigDecimal priceOf(HotelRecord hotel) {
    return hotels.findById(hotel.id()).orElseThrow().pricePerNight();
  }
}
