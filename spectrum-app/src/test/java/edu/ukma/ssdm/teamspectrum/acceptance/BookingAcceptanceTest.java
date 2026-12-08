/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.acceptance;

import static edu.ukma.ssdm.teamspectrum.db.jooq.Tables.BOOKINGS;
import static edu.ukma.ssdm.teamspectrum.db.jooq.Tables.HOTELS;
import static edu.ukma.ssdm.teamspectrum.db.jooq.Tables.ROOMS;
import static edu.ukma.ssdm.teamspectrum.db.jooq.Tables.USERS;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

import edu.ukma.ssdm.teamspectrum.config.AppConfig.JwtConfig;
import edu.ukma.ssdm.teamspectrum.db.jooq.enums.RoomStatus;
import edu.ukma.ssdm.teamspectrum.db.jooq.enums.RoomType;
import edu.ukma.ssdm.teamspectrum.db.jooq.enums.UserRole;
import edu.ukma.ssdm.teamspectrum.logic.auth.Role;
import edu.ukma.ssdm.teamspectrum.logic.auth.TokenFactoryImpl;
import edu.ukma.ssdm.teamspectrum.logic.auth.User;
import edu.ukma.ssdm.teamspectrum.logic.common.PositiveDuration;
import edu.ukma.ssdm.teamspectrum.logic.common.repository.RepositoryTestProfile;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Real HTTP-to-PostgreSQL scenarios; clocks advance without sleeping. */
@QuarkusTest
@TestProfile(BookingAcceptanceTest.Profile.class)
@Tag("integration")
@Tag("acceptance")
class BookingAcceptanceTest {
  private static final String SECRET = "acceptance-booking-secret-012345678901234567890";
  private static final String PATH = "/v1/api/bookings";
  private static final Instant NOW = Instant.parse("2030-06-01T09:00:00Z");
  @Inject DSLContext dsl;
  @InjectMock Clock clock;
  private UUID hotelId;
  private UUID roomId;
  private UUID clientId;
  private UUID strangerId;

  public static class Profile extends RepositoryTestProfile {
    @Override
    public Map<String, String> getConfigOverrides() {
      var config = new HashMap<>(super.getConfigOverrides());
      config.put("JWT_SECRET", SECRET);
      config.put("quarkus.scheduler.enabled", "false");
      return config;
    }
  }

  @BeforeEach
  void seed() {
    when(clock.instant()).thenReturn(NOW);
    when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    hotelId = UUID.randomUUID();
    roomId = UUID.randomUUID();
    clientId = UUID.randomUUID();
    strangerId = UUID.randomUUID();
    for (UUID user : new UUID[] {clientId, strangerId}) {
      dsl.insertInto(USERS)
          .set(USERS.ID, user)
          .set(USERS.EMAIL, user + "@example.test")
          .set(USERS.PASSWORD_HASH, "unused-test-hash")
          .set(USERS.ROLE, UserRole.CLIENT)
          .execute();
    }
    dsl.insertInto(HOTELS)
        .set(HOTELS.ID, hotelId)
        .set(HOTELS.NAME, hotelId.toString())
        .set(HOTELS.CITY, hotelId.toString())
        .set(HOTELS.PRICE_PER_NIGHT, new BigDecimal("100"))
        .set(HOTELS.RATING, 4.0)
        .execute();
    dsl.insertInto(ROOMS)
        .set(ROOMS.ID, roomId)
        .set(ROOMS.HOTEL_ID, hotelId)
        .set(ROOMS.ROOM_NUMBER, "101")
        .set(ROOMS.ROOM_TYPE, RoomType.DOUBLE)
        .set(ROOMS.ROOM_STATUS, RoomStatus.ACTIVE)
        .set(ROOMS.PRICE_PER_NIGHT, new BigDecimal("125.50"))
        .set(ROOMS.CURRENCY, "EUR")
        .execute();
  }

  @AfterEach
  void clean() {
    if (hotelId != null) {
      dsl.deleteFrom(BOOKINGS).where(BOOKINGS.HOTEL_ID.eq(hotelId)).execute();
      dsl.deleteFrom(ROOMS).where(ROOMS.HOTEL_ID.eq(hotelId)).execute();
      dsl.deleteFrom(HOTELS).where(HOTELS.ID.eq(hotelId)).execute();
      dsl.deleteFrom(USERS).where(USERS.ID.in(clientId, strangerId)).execute();
    }
  }

  @Test
  void lifecycleProtectsOwnershipInventoryAndRoomEdits() {
    String id = book("2030-06-05", "2030-06-07", 201);
    given()
        .cookie("access_token", token(clientId, Role.CLIENT))
        .get(PATH + "/" + id)
        .then()
        .statusCode(200)
        .body("status", equalTo("PENDING"))
        .body("currency", equalTo("EUR"))
        .body("totalPrice", equalTo(251.0f));
    book("2030-06-06", "2030-06-08", 409);
    given()
        .cookie("access_token", token(strangerId, Role.CLIENT))
        .get(PATH + "/" + id)
        .then()
        .statusCode(403);
    given()
        .cookie("access_token", token(strangerId, Role.CLIENT))
        .get(PATH)
        .then()
        .statusCode(200)
        .body("items", hasSize(0));
    String worker = token(UUID.randomUUID(), Role.WORKER);
    given()
        .cookie("access_token", worker)
        .contentType(ContentType.JSON)
        .put(PATH + "/" + id)
        .then()
        .statusCode(200)
        .body("status", equalTo("APPROVED"));
    given()
        .contentType(ContentType.JSON)
        .cookie("access_token", worker)
        .body(Map.of("roomNumber", "changed"))
        .put("/v1/api/hotels/" + hotelId + "/rooms/" + roomId)
        .then()
        .statusCode(409);
    rooms("2030-06-05", "2030-06-07", 0);
    given()
        .cookie("access_token", token(clientId, Role.CLIENT))
        .contentType(ContentType.JSON)
        .delete(PATH + "/" + id)
        .then()
        .statusCode(200)
        .body("status", equalTo("CANCELLED"));
    rooms("2030-06-05", "2030-06-07", 1);
    given()
        .cookie("access_token", worker)
        .contentType(ContentType.JSON)
        .put(PATH + "/" + id)
        .then()
        .statusCode(409);
    book("2030-06-05", "2030-06-07", 201);
    book("2030-06-07", "2030-06-08", 201);
  }

  @Test
  void roomEditsAndDeactivationAreBlockedUntilScheduledCheckOut() {
    dsl.update(ROOMS).set(ROOMS.CURRENCY, "USD").where(ROOMS.ID.eq(roomId)).execute();
    String id = book("2030-06-05", "2030-06-07", 201);
    String worker = token(UUID.randomUUID(), Role.WORKER);
    given()
        .cookie("access_token", worker)
        .contentType(ContentType.JSON)
        .put(PATH + "/" + id)
        .then()
        .statusCode(200)
        .body("status", equalTo("APPROVED"));

    var edit = Map.of("roomNumber", "changed");
    var deactivate = Map.of("roomStatus", "INACTIVE");
    // The default is 11:00 in Europe/Kyiv, which is UTC+03:00 on this date.
    Instant checkOut = Instant.parse("2030-06-07T08:00:00Z");
    when(clock.instant()).thenReturn(checkOut.minusSeconds(1));
    updateRoom(worker, edit, 409);
    updateRoom(worker, deactivate, 409);
    rooms("2030-06-07", "2030-06-08", 1);

    when(clock.instant()).thenReturn(checkOut);
    updateRoom(worker, edit, 200);
    updateRoom(worker, deactivate, 200);
  }

  private void updateRoom(String worker, Map<String, String> fields, int expectedStatus) {
    given()
        .cookie("access_token", worker)
        .contentType(ContentType.JSON)
        .body(fields)
        .put("/v1/api/hotels/" + hotelId + "/rooms/" + roomId)
        .then()
        .statusCode(expectedStatus);
  }

  @Test
  void adminPolicyIsSnapshottedAndExpirationWorksWithoutScheduler() {
    String settings = "/v1/api/hotels/" + hotelId + "/booking-settings";
    String admin = token(UUID.randomUUID(), Role.ADMIN);
    given()
        .cookie("access_token", admin)
        .get(settings)
        .then()
        .statusCode(200)
        .body("checkOutTime", equalTo("11:00"));
    String policy =
        """
        {"pendingBookingExpiration":"PT48H","checkInTime":"16:00","checkOutTime":"12:30","timeZone":"UTC"}
        """;
    given()
        .contentType(ContentType.JSON)
        .cookie("access_token", token(UUID.randomUUID(), Role.WORKER))
        .body(policy)
        .put(settings)
        .then()
        .statusCode(403);
    given()
        .contentType(ContentType.JSON)
        .cookie("access_token", admin)
        .body(policy)
        .put(settings)
        .then()
        .statusCode(200)
        .body("checkOutTime", equalTo("12:30"));
    given()
        .cookie("access_token", admin)
        .get(settings)
        .then()
        .statusCode(200)
        .body("checkOutTime", equalTo("12:30"));
    String id = book("2030-06-05", "2030-06-07", 201);
    given()
        .cookie("access_token", token(clientId, Role.CLIENT))
        .get(PATH + "/" + id)
        .then()
        .statusCode(200)
        .body("checkInAt", equalTo("2030-06-05T16:00:00Z"))
        .body("checkOutAt", equalTo("2030-06-07T12:30:00Z"))
        .body("expiresAt", equalTo("2030-06-03T16:00:00Z"));
    given()
        .contentType(ContentType.JSON)
        .cookie("access_token", admin)
        .body(
            """
            {"pendingBookingExpiration":"PT1H","checkInTime":"15:00","checkOutTime":"15:00","timeZone":"UTC"}
            """)
        .put(settings)
        .then()
        .statusCode(200);
    when(clock.instant()).thenReturn(Instant.parse("2030-06-03T16:00:00Z"));
    given()
        .cookie("access_token", token(clientId, Role.CLIENT))
        .get(PATH + "/" + id)
        .then()
        .statusCode(200)
        .body("status", equalTo("CANCELLED"))
        .body("checkOutAt", equalTo("2030-06-07T12:30:00Z"))
        .body("checkInAt", equalTo("2030-06-05T16:00:00Z"));
    given()
        .cookie("access_token", token(clientId, Role.CLIENT))
        .queryParam("status", "CANCELLED")
        .get(PATH)
        .then()
        .statusCode(200)
        .body("totalItems", equalTo(1));
    rooms("2030-06-05", "2030-06-07", 1);
    given()
        .cookie("access_token", token(UUID.randomUUID(), Role.WORKER))
        .contentType(ContentType.JSON)
        .put(PATH + "/" + id)
        .then()
        .statusCode(409);
    book("2030-06-05", "2030-06-07", 201);
  }

  @Test
  void lateRequestsRemainPendingAndClientCannotCancelAtCheckIn() {
    when(clock.instant()).thenReturn(Instant.parse("2030-06-05T10:00:00Z"));
    String id = book("2030-06-05", "2030-06-06", 201);
    when(clock.instant()).thenReturn(Instant.parse("2030-06-05T12:00:00Z"));
    given()
        .cookie("access_token", token(clientId, Role.CLIENT))
        .get(PATH + "/" + id)
        .then()
        .statusCode(200)
        .body("status", equalTo("PENDING"));
    given()
        .cookie("access_token", token(clientId, Role.CLIENT))
        .contentType(ContentType.JSON)
        .delete(PATH + "/" + id)
        .then()
        .statusCode(409);
    given()
        .cookie("access_token", token(UUID.randomUUID(), Role.WORKER))
        .contentType(ContentType.JSON)
        .delete(PATH + "/" + id)
        .then()
        .statusCode(200);
    assertEquals(1, dsl.fetchCount(BOOKINGS, BOOKINGS.HOTEL_ID.eq(hotelId)));
  }

  @Test
  void parsedInputsAndJsonMediaTypesProtectPersistedState() {
    given()
        .contentType(ContentType.JSON)
        .cookie("access_token", token(clientId, Role.CLIENT))
        .body(
            Map.of(
                "hotelId",
                hotelId,
                "roomId",
                roomId,
                "checkIn",
                "2030-06-07",
                "checkOut",
                "2030-06-05"))
        .post(PATH)
        .then()
        .statusCode(400);
    assertEquals(0, dsl.fetchCount(BOOKINGS, BOOKINGS.HOTEL_ID.eq(hotelId)));
    given()
        .contentType(ContentType.JSON)
        .cookie("access_token", token(UUID.randomUUID(), Role.ADMIN))
        .body(
            Map.of(
                "pendingBookingExpiration", "PT0.5S",
                "checkInTime", "15:00",
                "checkOutTime", "11:00",
                "timeZone", "UTC"))
        .put("/v1/api/hotels/" + hotelId + "/booking-settings")
        .then()
        .statusCode(400);
    assertEquals(
        86400L,
        dsl.select(HOTELS.PENDING_BOOKING_EXPIRATION_SECONDS)
            .from(HOTELS)
            .where(HOTELS.ID.eq(hotelId))
            .fetchSingle(HOTELS.PENDING_BOOKING_EXPIRATION_SECONDS));

    String id = book("2030-06-05", "2030-06-07", 201);
    String worker = token(UUID.randomUUID(), Role.WORKER);
    given().cookie("access_token", worker).put(PATH + "/" + id).then().statusCode(415);
    given()
        .cookie("access_token", worker)
        .contentType(ContentType.JSON)
        .put(PATH + "/" + id)
        .then()
        .statusCode(200);
    given()
        .cookie("access_token", token(clientId, Role.CLIENT))
        .contentType(ContentType.JSON)
        .body("{invalid json")
        .delete(PATH + "/" + id)
        .then()
        .statusCode(400);
    given()
        .cookie("access_token", token(clientId, Role.CLIENT))
        .get(PATH + "/" + id)
        .then()
        .statusCode(200)
        .body("status", equalTo("APPROVED"));
  }

  private String book(String checkIn, String checkOut, int status) {
    var response =
        given()
            .contentType(ContentType.JSON)
            .cookie("access_token", token(clientId, Role.CLIENT))
            .body(
                Map.of(
                    "hotelId", hotelId, "roomId", roomId, "checkIn", checkIn, "checkOut", checkOut))
            .post(PATH)
            .then()
            .statusCode(status)
            .extract()
            .response();
    return status == 201 ? response.jsonPath().getString("bookingId") : null;
  }

  private void rooms(String in, String out, int count) {
    given()
        .queryParam("checkIn", in)
        .queryParam("checkOut", out)
        .get("/v1/api/hotels/" + hotelId + "/rooms")
        .then()
        .statusCode(200)
        .body("items", hasSize(count))
        .body("totalItems", equalTo(count));
  }

  private String token(UUID user, Role role) {
    return new TokenFactoryImpl(
            new JwtConfig(SECRET, "spectrum-app", new PositiveDuration(Duration.ofMinutes(15))))
        .create(new User(user, user + "@example.test", "unused", role))
        .value();
  }
}
