/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.acceptance;

import static edu.ukma.ssdm.teamspectrum.api.auth.AuthController.authTokenName;
import static edu.ukma.ssdm.teamspectrum.db.jooq.Tables.BOOKINGS;
import static edu.ukma.ssdm.teamspectrum.db.jooq.Tables.HOTELS;
import static edu.ukma.ssdm.teamspectrum.db.jooq.Tables.ROOMS;
import static edu.ukma.ssdm.teamspectrum.db.jooq.Tables.USERS;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;

import edu.ukma.ssdm.teamspectrum.api.auth.LoginRequest;
import edu.ukma.ssdm.teamspectrum.api.auth.RegisterRequest;
import edu.ukma.ssdm.teamspectrum.db.jooq.enums.BookingStatus;
import edu.ukma.ssdm.teamspectrum.db.jooq.enums.RoomStatus;
import edu.ukma.ssdm.teamspectrum.db.jooq.enums.RoomType;
import edu.ukma.ssdm.teamspectrum.db.jooq.enums.UserRole;
import edu.ukma.ssdm.teamspectrum.logic.common.repository.RepositoryTestProfile;
import io.quarkus.elytron.security.common.BcryptUtil;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestProfile(UserBookingFlowAcceptanceTest.Profile.class)
@Tag("integration")
@Tag("acceptance")
class UserBookingFlowAcceptanceTest {
  private static final String BOOKINGS_PATH = "/v1/api/bookings";

  @Inject DSLContext dsl;

  public static class Profile extends RepositoryTestProfile {
    @Override
    public Map<String, String> getConfigOverrides() {
      var config = new HashMap<>(super.getConfigOverrides());
      config.put("JWT_SECRET", "user-booking-flow-test-secret-0123456789");
      return config;
    }
  }

  @Test
  void registeredClientSeesBookingApprovedByWorker() {
    UUID hotelId = UUID.randomUUID();
    dsl.insertInto(HOTELS)
        .set(HOTELS.ID, hotelId)
        .set(HOTELS.NAME, "Booking Flow Hotel")
        .set(HOTELS.CITY, "Kyiv")
        .set(HOTELS.PRICE_PER_NIGHT, new BigDecimal("100.00"))
        .set(HOTELS.RATING, 4.0)
        .execute();
    String firstRoomId = insertRoom(hotelId, "101");
    String selectedRoomId = insertRoom(hotelId, "102");
    String thirdRoomId = insertRoom(hotelId, "103");

    String workerEmail = "worker@example.test";
    String workerPassword = "worker-test-password";
    dsl.insertInto(USERS)
        .set(USERS.ID, UUID.randomUUID())
        .set(USERS.EMAIL, workerEmail)
        .set(USERS.PASSWORD_HASH, BcryptUtil.bcryptHash(workerPassword))
        .set(USERS.ROLE, UserRole.WORKER)
        .execute();

    String clientEmail = "client@example.test";
    String clientToken =
        given()
            .contentType(ContentType.JSON)
            .body(new RegisterRequest(clientEmail, "client-test-password"))
            .post("/v1/auth/register")
            .then()
            .statusCode(201)
            .cookie(authTokenName, notNullValue())
            .extract()
            .cookie(authTokenName);

    LocalDate checkIn = LocalDate.now(ZoneOffset.UTC).plusWeeks(1);
    LocalDate checkOut = checkIn.plusDays(2);
    String roomsPath = "/v1/api/hotels/" + hotelId + "/rooms";
    given()
        .cookie(authTokenName, clientToken)
        .queryParam("checkIn", checkIn.toString())
        .queryParam("checkOut", checkOut.toString())
        .get(roomsPath)
        .then()
        .statusCode(200)
        .body("totalItems", equalTo(3))
        .body("items.roomId", containsInAnyOrder(firstRoomId, selectedRoomId, thirdRoomId));

    String roomId =
        given()
            .cookie(authTokenName, clientToken)
            .get(roomsPath + "/" + selectedRoomId)
            .then()
            .statusCode(200)
            .body("roomId", equalTo(selectedRoomId))
            .body("hotelId", equalTo(hotelId.toString()))
            .body("roomNumber", equalTo("102"))
            .extract()
            .path("roomId");

    String bookingId =
        given()
            .cookie(authTokenName, clientToken)
            .contentType(ContentType.JSON)
            .body(
                Map.of(
                    "hotelId", hotelId.toString(),
                    "roomId", roomId,
                    "checkIn", checkIn.toString(),
                    "checkOut", checkOut.toString()))
            .post(BOOKINGS_PATH)
            .then()
            .statusCode(201)
            .body("bookingId", notNullValue())
            .extract()
            .path("bookingId");
    String bookingPath = BOOKINGS_PATH + "/" + bookingId;

    UUID clientId =
        dsl.select(USERS.ID)
            .from(USERS)
            .where(USERS.EMAIL.eq(clientEmail).and(USERS.ROLE.eq(UserRole.CLIENT)))
            .fetchSingle(USERS.ID);
    given()
        .cookie(authTokenName, clientToken)
        .get(bookingPath)
        .then()
        .statusCode(200)
        .body("bookingId", equalTo(bookingId))
        .body("clientId", equalTo(clientId.toString()))
        .body("roomId", equalTo(roomId))
        .body("checkIn", equalTo(checkIn.toString()))
        .body("checkOut", equalTo(checkOut.toString()))
        .body("status", equalTo("PENDING"));

    String workerToken =
        given()
            .contentType(ContentType.JSON)
            .body(new LoginRequest(workerEmail, workerPassword))
            .post("/v1/auth/login")
            .then()
            .statusCode(200)
            .cookie(authTokenName, notNullValue())
            .extract()
            .cookie(authTokenName);
    given()
        .cookie(authTokenName, workerToken)
        .contentType(ContentType.JSON)
        .put(bookingPath)
        .then()
        .statusCode(200)
        .body("bookingId", equalTo(bookingId))
        .body("status", equalTo("APPROVED"));

    given()
        .cookie(authTokenName, clientToken)
        .get(bookingPath)
        .then()
        .statusCode(200)
        .body("bookingId", equalTo(bookingId))
        .body("status", equalTo("APPROVED"))
        .body("approvedAt", notNullValue());
    assertEquals(
        BookingStatus.APPROVED,
        dsl.select(BOOKINGS.STATUS)
            .from(BOOKINGS)
            .where(BOOKINGS.ID.eq(UUID.fromString(bookingId)))
            .fetchSingle(BOOKINGS.STATUS));
  }

  private String insertRoom(UUID hotelId, String roomNumber) {
    UUID roomId = UUID.randomUUID();
    dsl.insertInto(ROOMS)
        .set(ROOMS.ID, roomId)
        .set(ROOMS.HOTEL_ID, hotelId)
        .set(ROOMS.ROOM_NUMBER, roomNumber)
        .set(ROOMS.ROOM_TYPE, RoomType.DOUBLE)
        .set(ROOMS.ROOM_STATUS, RoomStatus.ACTIVE)
        .set(ROOMS.PRICE_PER_NIGHT, new BigDecimal("100.00"))
        .set(ROOMS.CURRENCY, "EUR")
        .execute();
    return roomId.toString();
  }
}
