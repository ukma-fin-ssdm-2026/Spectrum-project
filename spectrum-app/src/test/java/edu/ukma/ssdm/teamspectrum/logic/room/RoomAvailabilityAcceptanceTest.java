/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.room;

import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Amenities.AMENITIES;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Bookings.BOOKINGS;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Hotels.HOTELS;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.RoomAmenities.ROOM_AMENITIES;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Rooms.ROOMS;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Users.USERS;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import edu.ukma.ssdm.teamspectrum.db.jooq.enums.BookingStatus;
import edu.ukma.ssdm.teamspectrum.db.jooq.enums.UserRole;
import edu.ukma.ssdm.teamspectrum.db.jooq.tables.records.BookingsRecord;
import edu.ukma.ssdm.teamspectrum.logic.common.SortOrder;
import edu.ukma.ssdm.teamspectrum.logic.common.repository.RepositoryTestProfile;
import edu.ukma.ssdm.teamspectrum.logic.hotel.*;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.javamoney.moneta.Money;
import org.jooq.DSLContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@QuarkusTest
@TestProfile(RoomAvailabilityAcceptanceTest.Profile.class)
@Tag("acceptance")
class RoomAvailabilityAcceptanceTest {
  private static final Instant NOW = Instant.parse("2030-06-01T12:00:00Z");
  private static final LocalDate IN = LocalDate.of(2030, 6, 10);
  private static final LocalDate OUT = IN.plusDays(3);
  @Inject RoomService rooms;
  @Inject HotelRepository hotels;
  @Inject DSLContext dsl;
  @Inject Validator validator;
  @InjectMock Clock clock;
  private UUID hotelId;
  private UUID clientId;

  public static class Profile extends RepositoryTestProfile {
    @Override
    public Map<String, String> getConfigOverrides() {
      var config = new HashMap<>(super.getConfigOverrides());
      config.put("quarkus.scheduler.enabled", "false");
      return config;
    }
  }

  @BeforeEach
  void setUp() {
    dsl.insertInto(AMENITIES, AMENITIES.NAME)
        .values("wifi")
        .values("pool")
        .onConflictDoNothing()
        .execute();
    when(clock.instant()).thenReturn(NOW);
    when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    hotelId = UUID.randomUUID();
    clientId = UUID.randomUUID();
    hotels.add(
        new HotelRecord(
            hotelId,
            "Availability " + hotelId,
            new HotelAddress("Kyiv", null, "Main", 1),
            null,
            new BigDecimal("999"),
            4.0,
            Set.of()));
    dsl.insertInto(USERS)
        .set(USERS.ID, clientId)
        .set(USERS.EMAIL, clientId + "@example.com")
        .set(USERS.PASSWORD_HASH, "test")
        .set(USERS.ROLE, UserRole.CLIENT)
        .execute();
  }

  @Test
  void requestDateValidationUsesTheInjectedClockEvenForHistoricalDates() {
    var historicalNow = Instant.parse("2020-06-01T12:00:00Z");
    var today = LocalDate.of(2020, 6, 1);
    when(clock.instant()).thenReturn(historicalNow);
    var hotelParams =
        new edu.ukma.ssdm.teamspectrum.api.hotel.GetHotelsParams(
            null, today, today.plusDays(1), null, null, null, null, List.of());
    var roomParams =
        new edu.ukma.ssdm.teamspectrum.api.room.GetRoomsParams(
            null, null, today, today.plusDays(1), null, null, Set.of(), null, null);
    assertTrue(validator.validate(hotelParams).isEmpty());
    assertTrue(validator.validate(roomParams).isEmpty());

    when(clock.instant()).thenReturn(historicalNow.plus(Duration.ofDays(2)));
    assertTrue(
        validator.validate(hotelParams).stream()
            .anyMatch(violation -> violation.getPropertyPath().toString().equals("checkIn")));
    assertTrue(
        validator.validate(roomParams).stream()
            .anyMatch(violation -> violation.getPropertyPath().toString().equals("checkIn")));
  }

  @AfterEach
  void cleanUp() {
    dsl.deleteFrom(BOOKINGS).where(BOOKINGS.HOTEL_ID.eq(hotelId)).execute();
    dsl.deleteFrom(ROOM_AMENITIES).where(ROOM_AMENITIES.HOTEL_ID.eq(hotelId)).execute();
    dsl.deleteFrom(ROOMS).where(ROOMS.HOTEL_ID.eq(hotelId)).execute();
    dsl.deleteFrom(HOTELS).where(HOTELS.ID.eq(hotelId)).execute();
    dsl.deleteFrom(USERS).where(USERS.ID.eq(clientId)).execute();
  }

  @Test
  void datedSearchUsesHalfOpenRangesEffectiveStatusAndCountsBeforePagination() {
    var expired = room(RoomType.SINGLE, RoomStatus.ACTIVE, 100, Set.of());
    var adjacent = room(RoomType.DOUBLE, RoomStatus.ACTIVE, 100, Set.of());
    var pending = room(RoomType.SINGLE, RoomStatus.ACTIVE, 100, Set.of());
    var approved = room(RoomType.SUITE, RoomStatus.ACTIVE, 100, Set.of());
    var cancelled = room(RoomType.SUITE, RoomStatus.ACTIVE, 100, Set.of());
    room(RoomType.DOUBLE, RoomStatus.INACTIVE, 100, Set.of());
    booking(expired, IN, OUT, BookingStatus.PENDING, NOW);
    booking(adjacent, IN.minusDays(2), IN, BookingStatus.APPROVED, null);
    booking(adjacent, OUT, OUT.plusDays(2), BookingStatus.PENDING, NOW.plusSeconds(60));
    booking(pending, IN.plusDays(1), OUT.plusDays(2), BookingStatus.PENDING, NOW.plusSeconds(60));
    booking(approved, IN.minusDays(1), IN.plusDays(1), BookingStatus.APPROVED, null);
    booking(cancelled, IN, OUT, BookingStatus.CANCELLED, null);

    var page = rooms.findPage(hotelId, criteria(null, Set.of(), 1));

    assertEquals(3, page.totalItems());
    assertEquals(1, page.items().size());
    assertEquals(
        Map.of(RoomType.SINGLE, 1L, RoomType.DOUBLE, 1L, RoomType.SUITE, 1L),
        page.availableCountsByType());
    assertEquals(6, rooms.findPage(hotelId, undated()).totalItems());
  }

  @Test
  void hotelRequiresOneAvailableActiveRoomWithAllAmenitiesAndRoomPrice() {
    room(RoomType.SINGLE, RoomStatus.ACTIVE, 100, Set.of("wifi"));
    room(RoomType.DOUBLE, RoomStatus.ACTIVE, 100, Set.of("pool"));
    room(RoomType.SUITE, RoomStatus.INACTIVE, 100, Set.of("wifi", "pool"));
    room(RoomType.SUITE, RoomStatus.ACTIVE, 300, Set.of("wifi", "pool"));
    var matching = room(RoomType.DOUBLE, RoomStatus.ACTIVE, 120, Set.of("wifi", "pool"));
    booking(matching, IN, OUT, BookingStatus.APPROVED, null);
    var criteria =
        new HotelSearchCriteria(
            "Kyiv",
            IN,
            OUT,
            BigDecimal.ZERO,
            new BigDecimal("150"),
            null,
            null,
            Set.of("wifi", "pool"),
            0,
            10);

    assertFalse(
        hotels.findPage(criteria, 0, 10).items().stream().anyMatch(h -> h.id().equals(hotelId)));
    dsl.update(BOOKINGS)
        .set(BOOKINGS.STATUS, BookingStatus.CANCELLED)
        .where(BOOKINGS.ROOM_ID.eq(matching))
        .execute();
    assertTrue(
        hotels.findPage(criteria, 0, 10).items().stream().anyMatch(h -> h.id().equals(hotelId)));
  }

  @ParameterizedTest
  @CsvSource({
    "PENDING,false,true",
    "APPROVED,false,true",
    "PENDING,true,false",
    "CANCELLED,false,false"
  })
  void roomEditAndDeactivationGuardUsesEffectiveBookings(
      String status, boolean expired, boolean blocked) {
    var room = room(RoomType.SINGLE, RoomStatus.ACTIVE, 100, Set.of());
    booking(room, IN, OUT, BookingStatus.valueOf(status), expired ? NOW : NOW.plusSeconds(60));
    var edit = new UpdateRoomCommand("edited", null, null, null, null);
    var deactivate = new UpdateRoomCommand(null, null, null, RoomStatus.INACTIVE, null);

    var editResult = rooms.update(hotelId, room, edit);
    var deactivateResult = rooms.update(hotelId, room, deactivate);

    if (blocked) {
      assertInstanceOf(RoomMutationResult.BookingConflict.class, editResult);
      assertInstanceOf(RoomMutationResult.BookingConflict.class, deactivateResult);
      assertEquals(RoomStatus.ACTIVE, rooms.findById(hotelId, room).orElseThrow().roomStatus());
    } else {
      assertInstanceOf(RoomMutationResult.Success.class, editResult);
      assertInstanceOf(RoomMutationResult.Success.class, deactivateResult);
    }
    assertEquals(
        2L,
        dsl.select(ROOMS.BOOKING_REVISION)
            .from(ROOMS)
            .where(ROOMS.ID.eq(room))
            .fetchSingle(ROOMS.BOOKING_REVISION));
  }

  @Test
  void completedStayDoesNotBlockEditsAndCurrentStayDoes() {
    var room = room(RoomType.SINGLE, RoomStatus.ACTIVE, 100, Set.of());
    var today = LocalDate.ofInstant(NOW, ZoneOffset.UTC);
    booking(room, today.minusDays(2), today, BookingStatus.APPROVED, null);
    var edit = new UpdateRoomCommand("edited", null, null, null, null);
    assertInstanceOf(RoomMutationResult.Success.class, rooms.update(hotelId, room, edit));
    booking(room, today.minusDays(1), today.plusDays(1), BookingStatus.APPROVED, null);
    assertInstanceOf(RoomMutationResult.BookingConflict.class, rooms.update(hotelId, room, edit));
  }

  @Test
  void eachPageSamplesClockOnceEvenWhenExpiryWouldChangeBetweenStatements() {
    var room = room(RoomType.SINGLE, RoomStatus.ACTIVE, 100, Set.of());
    booking(room, IN, OUT, BookingStatus.PENDING, NOW.plusSeconds(1));
    when(clock.instant()).thenReturn(NOW, NOW.plusSeconds(2));
    clearInvocations(clock);
    var page = rooms.findPage(hotelId, criteria(null, Set.of(), 10));
    assertEquals(0, page.totalItems());
    assertTrue(page.items().isEmpty());
    assertEquals(0L, page.availableCountsByType().get(RoomType.SINGLE));
    verify(clock, times(1)).instant();

    when(clock.instant()).thenReturn(NOW, NOW.plusSeconds(2));
    clearInvocations(clock);
    var hotelCriteria =
        new HotelSearchCriteria(null, IN, OUT, null, null, null, null, Set.of(), 0, 10);
    var hotelPage = hotels.findPage(hotelCriteria, 0, 10);
    assertFalse(hotelPage.items().stream().anyMatch(h -> h.id().equals(hotelId)));
    verify(clock, times(1)).instant();
  }

  private UUID room(RoomType type, RoomStatus status, int price, Set<String> amenities) {
    UUID id = UUID.randomUUID();
    assertInstanceOf(
        RoomMutationResult.Success.class,
        rooms.create(
            hotelId,
            new CreateRoomCommand(
                id, id.toString(), type, Money.of(price, "USD"), status, amenities)));
    return id;
  }

  private void booking(
      UUID roomId, LocalDate in, LocalDate out, BookingStatus status, Instant expiry) {
    var record = new BookingsRecord();
    record.setId(UUID.randomUUID());
    record.setHotelId(hotelId);
    record.setRoomId(roomId);
    record.setClientId(clientId);
    record.setCheckIn(in);
    record.setCheckOut(out);
    record.setStatus(status);
    record.setCheckInAt(in.atStartOfDay().atOffset(ZoneOffset.UTC));
    record.setCheckOutAt(out.atStartOfDay().atOffset(ZoneOffset.UTC));
    record.setExpiresAt(expiry == null ? null : expiry.atOffset(ZoneOffset.UTC));
    record.setCreatedAt(NOW.minusSeconds(60).atOffset(ZoneOffset.UTC));
    record.setPricePerNight(BigDecimal.TEN);
    record.setCurrency("USD");
    record.setTotalPrice(BigDecimal.TEN);
    dsl.insertInto(BOOKINGS).set(record).execute();
  }

  private static RoomSearchCriteria criteria(RoomType type, Set<String> amenities, int limit) {
    return new RoomSearchCriteria(
        type,
        null,
        IN,
        OUT,
        null,
        null,
        amenities,
        RoomSortBy.ROOM_NUMBER,
        SortOrder.ASC,
        0,
        limit);
  }

  private static RoomSearchCriteria undated() {
    return new RoomSearchCriteria(
        null, null, null, null, null, null, Set.of(), RoomSortBy.ROOM_NUMBER, SortOrder.ASC, 0, 10);
  }
}
