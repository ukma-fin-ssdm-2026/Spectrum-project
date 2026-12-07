/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.booking;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import edu.ukma.ssdm.teamspectrum.api.ControllerTestProfile;
import edu.ukma.ssdm.teamspectrum.api.auth.AuthController;
import edu.ukma.ssdm.teamspectrum.config.AppConfig.JwtConfig;
import edu.ukma.ssdm.teamspectrum.logic.auth.Role;
import edu.ukma.ssdm.teamspectrum.logic.auth.TokenFactoryImpl;
import edu.ukma.ssdm.teamspectrum.logic.auth.User;
import edu.ukma.ssdm.teamspectrum.logic.booking.BookingActor;
import edu.ukma.ssdm.teamspectrum.logic.booking.BookingLookupResult;
import edu.ukma.ssdm.teamspectrum.logic.booking.BookingMutationResult;
import edu.ukma.ssdm.teamspectrum.logic.booking.BookingPage;
import edu.ukma.ssdm.teamspectrum.logic.booking.BookingPageResult;
import edu.ukma.ssdm.teamspectrum.logic.booking.BookingRecord;
import edu.ukma.ssdm.teamspectrum.logic.booking.BookingSearchCriteria;
import edu.ukma.ssdm.teamspectrum.logic.booking.BookingService;
import edu.ukma.ssdm.teamspectrum.logic.booking.BookingStatus;
import edu.ukma.ssdm.teamspectrum.logic.booking.CancelBookingCommand;
import edu.ukma.ssdm.teamspectrum.logic.booking.CreateBookingCommand;
import edu.ukma.ssdm.teamspectrum.logic.common.PositiveDuration;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import io.smallrye.jwt.build.Jwt;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

@QuarkusTest
@TestProfile(ControllerTestProfile.class)
@Tag("integration")
class BookingControllerTest {
  private static final String BASE = "/v1/api/bookings";
  private static final UUID CLIENT = UUID.randomUUID();
  private static final UUID ROOM = UUID.randomUUID();
  private static final UUID HOTEL = UUID.randomUUID();
  private static final UUID ID = UUID.randomUUID();
  private static final LocalDate CHECK_IN = LocalDate.of(2030, 5, 1);
  private static final LocalDate CHECK_OUT = CHECK_IN.plusDays(3);
  private static final String REQUEST =
      """
      {"hotelId":"%s","roomId":"%s","checkIn":"2030-05-01","checkOut":"2030-05-04"}
      """
          .formatted(HOTEL, ROOM);

  @InjectMock BookingService service;

  @Test
  void createUsesSubjectAndReturnsPriceSnapshots() {
    when(service.create(CLIENT, new CreateBookingCommand(HOTEL, ROOM, CHECK_IN, CHECK_OUT)))
        .thenReturn(new BookingMutationResult.Success(booking()));
    given()
        .cookie(AuthController.authTokenName, token(Role.CLIENT))
        .contentType(ContentType.JSON)
        .body(REQUEST)
        .contentType(ContentType.JSON)
        .post(BASE)
        .then()
        .statusCode(201)
        .body("bookingId", equalTo(ID.toString()))
        .body("clientId", equalTo(CLIENT.toString()))
        .body("pricePerNight", equalTo(100))
        .body("currency", equalTo("USD"))
        .body("totalPrice", equalTo(300));
    verify(service).create(CLIENT, new CreateBookingCommand(HOTEL, ROOM, CHECK_IN, CHECK_OUT));
  }

  @ParameterizedTest
  @EnumSource(
      value = Role.class,
      names = {"WORKER", "ADMIN"})
  void onlyClientsMayCreate(Role role) {
    given()
        .cookie(AuthController.authTokenName, token(role))
        .contentType(ContentType.JSON)
        .body(REQUEST)
        .contentType(ContentType.JSON)
        .post(BASE)
        .then()
        .statusCode(403);
    verifyNoInteractions(service);
  }

  @Test
  void unauthenticatedRequestsAreRejected() {
    given().get(BASE).then().statusCode(401);
    given().contentType(ContentType.JSON).body(REQUEST).post(BASE).then().statusCode(401);
    verifyNoInteractions(service);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{}",
        "{\"hotelId\":\"not-a-uuid\"}",
        "{\"roomId\":\"not-a-uuid\"}",
        "{\"checkIn\":\"tomorrow\"}"
      })
  void malformedCreateDoesNotCallService(String request) {
    given()
        .cookie(AuthController.authTokenName, token(Role.CLIENT))
        .contentType(ContentType.JSON)
        .body(request)
        .contentType(ContentType.JSON)
        .post(BASE)
        .then()
        .statusCode(400);
    verifyNoInteractions(service);
  }

  @Test
  void invalidStayOrderReturnsBadRequestBeforeService() {
    String request =
        """
        {"hotelId":"%s","roomId":"%s","checkIn":"2030-05-04","checkOut":"2030-05-01"}
        """
            .formatted(HOTEL, ROOM);
    given()
        .cookie(AuthController.authTokenName, token(Role.CLIENT))
        .contentType(ContentType.JSON)
        .body(request)
        .contentType(ContentType.JSON)
        .post(BASE)
        .then()
        .statusCode(400);
    verifyNoInteractions(service);
  }

  @Test
  void clientListPassesOwnerScopeAndFilters() {
    var actor = new BookingActor(CLIENT, false);
    var criteria = new BookingSearchCriteria(HOTEL, null, BookingStatus.PENDING);
    when(service.findPage(actor, criteria, 20, 10))
        .thenReturn(new BookingPageResult.Success(new BookingPage(List.of(booking()), 21)));
    given()
        .cookie(AuthController.authTokenName, token(Role.CLIENT))
        .queryParam("hotelId", HOTEL)
        .queryParam("status", "PENDING")
        .queryParam("page", 2)
        .get(BASE)
        .then()
        .statusCode(200)
        .body("items[0].bookingId", equalTo(ID.toString()))
        .body("totalItems", equalTo(21))
        .body("currentPage", equalTo(2))
        .body("totalPages", equalTo(3));
    verify(service).findPage(actor, criteria, 20, 10);
  }

  @Test
  void workerListPassesGlobalScope() {
    when(service.findPage(eq(new BookingActor(CLIENT, true)), any(), eq(0), eq(10)))
        .thenReturn(new BookingPageResult.Success(new BookingPage(List.of(), 0)));
    given()
        .cookie(AuthController.authTokenName, token(Role.WORKER))
        .get(BASE)
        .then()
        .statusCode(200);
  }

  @Test
  void adminHasNoImplicitBookingPermissions() {
    String token = token(Role.ADMIN);
    given().cookie(AuthController.authTokenName, token).get(BASE).then().statusCode(403);
    given()
        .cookie(AuthController.authTokenName, token)
        .contentType(ContentType.JSON)
        .post(BASE + "/" + ID + "/approve")
        .then()
        .statusCode(403);
    given()
        .cookie(AuthController.authTokenName, token)
        .contentType(ContentType.JSON)
        .post(BASE + "/" + ID + "/cancel")
        .then()
        .statusCode(403);
    verifyNoInteractions(service);
  }

  @Test
  void missingBookingReturnsNotFound() {
    when(service.findById(ID, new BookingActor(CLIENT, false)))
        .thenReturn(new BookingLookupResult.NotFound());
    given()
        .cookie(AuthController.authTokenName, token(Role.CLIENT))
        .get(BASE + "/" + ID)
        .then()
        .statusCode(404);
  }

  @Test
  void otherClientsBookingReturnsForbidden() {
    when(service.findById(ID, new BookingActor(CLIENT, false)))
        .thenReturn(new BookingLookupResult.Forbidden());
    given()
        .cookie(AuthController.authTokenName, token(Role.CLIENT))
        .get(BASE + "/" + ID)
        .then()
        .statusCode(403);
  }

  @Test
  void transientReadFailureReturnsServiceUnavailable() {
    when(service.findById(ID, new BookingActor(CLIENT, false)))
        .thenReturn(new BookingLookupResult.TemporarilyUnavailable());
    given()
        .cookie(AuthController.authTokenName, token(Role.CLIENT))
        .get(BASE + "/" + ID)
        .then()
        .statusCode(503)
        .header("Retry-After", equalTo("1"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"page=-1", "limit=0", "status=UNKNOWN", "page=2147483647&limit=100"})
  void invalidListParametersDoNotCallService(String query) {
    given()
        .cookie(AuthController.authTokenName, token(Role.CLIENT))
        .get(BASE + "?" + query)
        .then()
        .statusCode(400);
    verifyNoInteractions(service);
  }

  @Test
  void clientCannotApprove() {
    given()
        .cookie(AuthController.authTokenName, token(Role.CLIENT))
        .contentType(ContentType.JSON)
        .post(BASE + "/" + ID + "/approve")
        .then()
        .statusCode(403);
    verifyNoInteractions(service);
  }

  @Test
  void workerCanApproveWithJsonContentTypeAndNoBody() {
    when(service.approve(ID)).thenReturn(new BookingMutationResult.Success(booking()));
    given()
        .cookie(AuthController.authTokenName, token(Role.WORKER))
        .contentType(ContentType.JSON)
        .post(BASE + "/" + ID + "/approve")
        .then()
        .statusCode(200);
    verify(service).approve(ID);
  }

  @Test
  void mutationFailuresHaveDistinctStatuses() {
    when(service.approve(ID)).thenReturn(new BookingMutationResult.Conflict());
    given()
        .cookie(AuthController.authTokenName, token(Role.WORKER))
        .contentType(ContentType.JSON)
        .post(BASE + "/" + ID + "/approve")
        .then()
        .statusCode(409);
    when(service.approve(ID)).thenReturn(new BookingMutationResult.TemporarilyUnavailable());
    given()
        .cookie(AuthController.authTokenName, token(Role.WORKER))
        .contentType(ContentType.JSON)
        .post(BASE + "/" + ID + "/approve")
        .then()
        .statusCode(503)
        .header("Retry-After", equalTo("1"));
  }

  @Test
  void cancellationPassesActorAndReason() {
    when(service.cancel(
            ID, new BookingActor(CLIENT, false), new CancelBookingCommand("Changed plans")))
        .thenReturn(new BookingMutationResult.Success(booking()));
    given()
        .cookie(AuthController.authTokenName, token(Role.CLIENT))
        .contentType(ContentType.JSON)
        .body("{\"reason\":\"Changed plans\"}")
        .contentType(ContentType.JSON)
        .post(BASE + "/" + ID + "/cancel")
        .then()
        .statusCode(200);
    verify(service)
        .cancel(ID, new BookingActor(CLIENT, false), new CancelBookingCommand("Changed plans"));
  }

  @Test
  void cancellationSupportsEmptyBody() {
    when(service.cancel(ID, new BookingActor(CLIENT, false), new CancelBookingCommand(null)))
        .thenReturn(new BookingMutationResult.Success(booking()));
    given()
        .cookie(AuthController.authTokenName, token(Role.CLIENT))
        .contentType(ContentType.JSON)
        .post(BASE + "/" + ID + "/cancel")
        .then()
        .statusCode(200);
  }

  @Test
  void malformedCancellationJsonReturnsBadRequest() {
    given()
        .cookie(AuthController.authTokenName, token(Role.CLIENT))
        .contentType(ContentType.JSON)
        .body("{")
        .contentType(ContentType.JSON)
        .post(BASE + "/" + ID + "/cancel")
        .then()
        .statusCode(400);
    verifyNoInteractions(service);
  }

  @Test
  void overlongCancellationReasonReturnsValidationError() {
    given()
        .cookie(AuthController.authTokenName, token(Role.CLIENT))
        .contentType(ContentType.JSON)
        .body("{\"reason\":\"" + "x".repeat(1001) + "\"}")
        .contentType(ContentType.JSON)
        .post(BASE + "/" + ID + "/cancel")
        .then()
        .statusCode(400)
        .body("fields[0].path", equalTo("reason"));
    verifyNoInteractions(service);
  }

  @Test
  void cancellationAuthorizationFailureReturnsForbidden() {
    when(service.cancel(ID, new BookingActor(CLIENT, false), new CancelBookingCommand(null)))
        .thenReturn(new BookingMutationResult.Forbidden());
    given()
        .cookie(AuthController.authTokenName, token(Role.CLIENT))
        .contentType(ContentType.JSON)
        .post(BASE + "/" + ID + "/cancel")
        .then()
        .statusCode(403);
  }

  @Test
  void successfulLookupReturnsBooking() {
    when(service.findById(ID, new BookingActor(CLIENT, false)))
        .thenReturn(new BookingLookupResult.Found(booking()));
    given()
        .cookie(AuthController.authTokenName, token(Role.CLIENT))
        .get(BASE + "/" + ID)
        .then()
        .statusCode(200)
        .body("bookingId", equalTo(ID.toString()));
  }

  @Test
  void transientListFailureReturnsServiceUnavailable() {
    when(service.findPage(eq(new BookingActor(CLIENT, false)), any(), eq(0), eq(10)))
        .thenReturn(new BookingPageResult.TemporarilyUnavailable());
    given()
        .cookie(AuthController.authTokenName, token(Role.CLIENT))
        .get(BASE)
        .then()
        .statusCode(503)
        .header("Retry-After", equalTo("1"));
  }

  @Test
  void emptyMutationsRequireJsonContentType() {
    given()
        .cookie(AuthController.authTokenName, token(Role.WORKER))
        .post(BASE + "/" + ID + "/approve")
        .then()
        .statusCode(415);
    given()
        .cookie(AuthController.authTokenName, token(Role.CLIENT))
        .post(BASE + "/" + ID + "/cancel")
        .then()
        .statusCode(415);
    verifyNoInteractions(service);
  }

  @Test
  void mutationsRejectOtherMediaTypes() {
    given()
        .cookie(AuthController.authTokenName, token(Role.WORKER))
        .contentType(ContentType.TEXT)
        .body("{}")
        .post(BASE + "/" + ID + "/approve")
        .then()
        .statusCode(415);
    given()
        .cookie(AuthController.authTokenName, token(Role.CLIENT))
        .contentType(ContentType.TEXT)
        .body("{}")
        .post(BASE + "/" + ID + "/cancel")
        .then()
        .statusCode(415);
    verifyNoInteractions(service);
  }

  @Test
  void invalidJwtSubjectReturnsUnauthorized() {
    String malformedSubjectToken =
        Jwt.issuer("spectrum-app")
            .subject("not-a-uuid")
            .groups(Set.of("CLIENT"))
            .expiresIn(Duration.ofMinutes(15))
            .jws()
            .signWithSecret("test-secret-for-controller-tests");
    given()
        .cookie(AuthController.authTokenName, malformedSubjectToken)
        .get(BASE + "/" + ID)
        .then()
        .statusCode(401);
    verifyNoInteractions(service);
  }

  private BookingRecord booking() {
    Instant created = Instant.parse("2030-04-01T12:00:00Z");
    return new BookingRecord(
        ID,
        HOTEL,
        ROOM,
        CLIENT,
        CHECK_IN,
        CHECK_OUT,
        BookingStatus.PENDING,
        Instant.parse("2030-05-01T12:00:00Z"),
        Instant.parse("2030-05-04T12:00:00Z"),
        created.plus(Duration.ofDays(1)),
        created,
        null,
        null,
        null,
        new BigDecimal("100"),
        "USD",
        new BigDecimal("300"));
  }

  private String token(Role role) {
    return new TokenFactoryImpl(
            new JwtConfig(
                "test-secret-for-controller-tests",
                "spectrum-app",
                new PositiveDuration(Duration.ofMinutes(15))))
        .create(new User(CLIENT, "email-is-not-the-subject@example.com", "hash", role))
        .value();
  }
}
