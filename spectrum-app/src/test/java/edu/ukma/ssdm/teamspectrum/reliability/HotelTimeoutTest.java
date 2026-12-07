/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.reliability;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import edu.ukma.ssdm.teamspectrum.logic.hotel.HotelService;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.util.UUID;
import org.jooq.exception.DataAccessException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * A database timeout is a temporary failure: the client gets 503 with Retry-After and a message it
 * can show, not a bare 500. Other database errors are not reported as temporary.
 */
@QuarkusTest
@TestProfile(BaseTestProfile.class)
@Tag("reliability")
class HotelTimeoutTest {
  @InjectMock HotelService hotelService;

  @Test
  void getHotelReturnsServiceUnavailableWithRetryAfterWhenTheDatabaseTimesOut() {
    var hotelId = UUID.randomUUID();
    when(hotelService.findById(hotelId))
        .thenThrow(
            new DataAccessException(
                "Hotel lookup timed out", new SQLTimeoutException("Query timed out")));

    given()
        .when()
        .get("/v1/api/hotels/" + hotelId)
        .then()
        .statusCode(503)
        .header("Retry-After", equalTo("5"))
        .body("message", equalTo("The database did not respond in time. Please try again later."))
        .body("message", not(containsString("Query timed out")));

    verify(hotelService).findById(hotelId);
  }

  @Test
  void getHotelReturnsServiceUnavailableWhenTheDatabaseCannotBeReached() {
    var hotelId = UUID.randomUUID();
    when(hotelService.findById(hotelId))
        .thenThrow(
            new DataAccessException(
                "No connection", new SQLException("Connection refused", "08001")));

    given()
        .when()
        .get("/v1/api/hotels/" + hotelId)
        .then()
        .statusCode(503)
        .header("Retry-After", equalTo("5"))
        .body("message", equalTo("The database is unavailable. Please try again later."));
  }

  @Test
  void otherDatabaseErrorsAreNotReportedAsTemporary() {
    var hotelId = UUID.randomUUID();
    when(hotelService.findById(hotelId))
        .thenThrow(new DataAccessException("Broken query", new IllegalStateException("bug")));

    given().when().get("/v1/api/hotels/" + hotelId).then().statusCode(500);
  }
}
