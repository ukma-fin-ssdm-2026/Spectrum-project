/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.hotelsettings;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import edu.ukma.ssdm.teamspectrum.api.ControllerTestProfile;
import edu.ukma.ssdm.teamspectrum.api.auth.AuthController;
import edu.ukma.ssdm.teamspectrum.config.AppConfig.JwtConfig;
import edu.ukma.ssdm.teamspectrum.logic.auth.Role;
import edu.ukma.ssdm.teamspectrum.logic.auth.TokenFactoryImpl;
import edu.ukma.ssdm.teamspectrum.logic.auth.User;
import edu.ukma.ssdm.teamspectrum.logic.common.PositiveDuration;
import edu.ukma.ssdm.teamspectrum.logic.hotelsettings.HotelBookingSettings;
import edu.ukma.ssdm.teamspectrum.logic.hotelsettings.HotelBookingSettingsResult;
import edu.ukma.ssdm.teamspectrum.logic.hotelsettings.HotelBookingSettingsService;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import java.time.Duration;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

@QuarkusTest
@TestProfile(ControllerTestProfile.class)
@Tag("integration")
class BookingSettingsControllerTest {
  private static final UUID HOTEL = UUID.randomUUID();
  private static final String BASE = "/v1/api/hotels/" + HOTEL + "/booking-settings";
  private static final String REQUEST =
      """
      {"pendingBookingExpiration":"PT24H","checkInTime":"15:00","checkOutTime":"11:00","timeZone":"Europe/Kyiv"}
      """;
  private static final HotelBookingSettings SETTINGS =
      new HotelBookingSettings(86400, LocalTime.of(15, 0), LocalTime.of(11, 0), "Europe/Kyiv");
  @InjectMock HotelBookingSettingsService service;

  @Test
  void getSerializesPolicyAsIsoDurationAndZone() {
    when(service.findByHotelId(HOTEL)).thenReturn(new HotelBookingSettingsResult.Success(SETTINGS));
    given()
        .cookie(AuthController.authTokenName, token(Role.ADMIN))
        .get(BASE)
        .then()
        .statusCode(200)
        .body("pendingBookingExpiration", equalTo("PT24H"))
        .body("checkInTime", equalTo("15:00"))
        .body("checkOutTime", equalTo("11:00"))
        .body("timeZone", equalTo("Europe/Kyiv"));
  }

  @Test
  void putConvertsAndReturnsPolicy() {
    when(service.update(HOTEL, SETTINGS))
        .thenReturn(new HotelBookingSettingsResult.Success(SETTINGS));
    given()
        .cookie(AuthController.authTokenName, token(Role.ADMIN))
        .contentType(ContentType.JSON)
        .body(REQUEST)
        .put(BASE)
        .then()
        .statusCode(200)
        .body("pendingBookingExpiration", equalTo("PT24H"));
    verify(service).update(HOTEL, SETTINGS);
  }

  @ParameterizedTest
  @EnumSource(
      value = Role.class,
      names = {"CLIENT", "WORKER"})
  void onlyAdminCanReadOrWriteSettings(Role role) {
    given().cookie(AuthController.authTokenName, token(role)).get(BASE).then().statusCode(403);
    given()
        .cookie(AuthController.authTokenName, token(role))
        .contentType(ContentType.JSON)
        .body(REQUEST)
        .put(BASE)
        .then()
        .statusCode(403);
    verifyNoInteractions(service);
  }

  @Test
  void unauthenticatedSettingsAreRejected() {
    given().get(BASE).then().statusCode(401);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{}",
        "{\"pendingBookingExpiration\":\"PT0S\",\"checkInTime\":\"15:00\",\"checkOutTime\":\"11:00\",\"timeZone\":\"Europe/Kyiv\"}",
        "{\"pendingBookingExpiration\":\"-PT1H\",\"checkInTime\":\"15:00\",\"checkOutTime\":\"11:00\",\"timeZone\":\"Europe/Kyiv\"}",
        "{\"pendingBookingExpiration\":\"a"
            + " day\",\"checkInTime\":\"15:00\",\"checkOutTime\":\"11:00\",\"timeZone\":\"Europe/Kyiv\"}",
        "{\"pendingBookingExpiration\":\"PT1H\",\"checkInTime\":\"25:00\",\"checkOutTime\":\"11:00\",\"timeZone\":\"Europe/Kyiv\"}",
        "{\"pendingBookingExpiration\":\"PT1H\",\"checkInTime\":\"15:00\",\"checkOutTime\":\"11:00\",\"timeZone\":\"invalid\"}"
      })
  void invalidPolicyDoesNotCallService(String request) {
    given()
        .cookie(AuthController.authTokenName, token(Role.ADMIN))
        .contentType(ContentType.JSON)
        .body(request)
        .put(BASE)
        .then()
        .statusCode(400);
    verifyNoInteractions(service);
  }

  @Test
  void nonexistentHotelReturnsNotFound() {
    when(service.findByHotelId(HOTEL)).thenReturn(new HotelBookingSettingsResult.NotFound());
    given()
        .cookie(AuthController.authTokenName, token(Role.ADMIN))
        .get(BASE)
        .then()
        .statusCode(404);
  }

  @Test
  void unavailableReadAndUpdateReturn503() {
    when(service.findByHotelId(HOTEL))
        .thenReturn(new HotelBookingSettingsResult.TemporarilyUnavailable());
    when(service.update(HOTEL, SETTINGS))
        .thenReturn(new HotelBookingSettingsResult.TemporarilyUnavailable());
    given()
        .cookie(AuthController.authTokenName, token(Role.ADMIN))
        .get(BASE)
        .then()
        .statusCode(503)
        .header("Retry-After", equalTo("1"));
    given()
        .cookie(AuthController.authTokenName, token(Role.ADMIN))
        .contentType(ContentType.JSON)
        .body(REQUEST)
        .put(BASE)
        .then()
        .statusCode(503)
        .header("Retry-After", equalTo("1"));
  }

  @Test
  void fractionalCheckInTimeHasFieldError() {
    given()
        .cookie(AuthController.authTokenName, token(Role.ADMIN))
        .contentType(ContentType.JSON)
        .body(REQUEST.replace("15:00", "15:00:00.001"))
        .put(BASE)
        .then()
        .statusCode(400)
        .body("fields[0].path", equalTo("checkInTime"));
    verifyNoInteractions(service);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"noon", "11:00:00.001", "15:00:01"})
  void invalidCheckOutTimeHasFieldError(String time) {
    String body =
        time == null
            ? REQUEST.replace("\"checkOutTime\":\"11:00\",", "")
            : REQUEST.replace("11:00", time);
    given()
        .cookie(AuthController.authTokenName, token(Role.ADMIN))
        .contentType(ContentType.JSON)
        .body(body)
        .put(BASE)
        .then()
        .statusCode(400)
        .body("fields[0].path", equalTo("checkOutTime"));
    verifyNoInteractions(service);
  }

  private String token(Role role) {
    return new TokenFactoryImpl(
            new JwtConfig(
                "test-secret-for-controller-tests",
                "spectrum-app",
                new PositiveDuration(Duration.ofMinutes(15))))
        .create(new User(UUID.randomUUID(), "person@example.com", "hash", role))
        .value();
  }
}
