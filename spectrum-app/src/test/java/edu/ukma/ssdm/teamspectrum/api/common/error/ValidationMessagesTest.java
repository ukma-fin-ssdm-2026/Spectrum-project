/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.common.error;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;

import edu.ukma.ssdm.teamspectrum.api.ControllerTestProfile;
import edu.ukma.ssdm.teamspectrum.logic.auth.AuthService;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The web client asks for Ukrainian messages; the built-in Hibernate Validator translation has
 * Russianisms ("не може бути пустим"), so the project provides its own. Clients that do not ask
 * for a language get English.
 */
@QuarkusTest
@TestProfile(ControllerTestProfile.class)
@Tag("integration")
class ValidationMessagesTest {
  @InjectMock AuthService authService;

  final String invalidRegistration =
      """
      {"email":"","password":"short"}
      """;

  @Test
  void validationMessagesAreUkrainianWhenTheClientAsksForUkrainian() {
    given()
        .contentType(ContentType.JSON)
        .header("Accept-Language", "uk")
        .body(invalidRegistration)
        .when()
        .post("/v1/auth/register")
        .then()
        .statusCode(400)
        .body("fields.message", hasItems("Заповніть це поле.", "Довжина має бути від 12 до 72."))
        .body("fields.message", not(hasItem("не може бути пустим")));
  }

  @Test
  void validationMessagesAreEnglishByDefault() {
    given()
        .contentType(ContentType.JSON)
        .body(invalidRegistration)
        .when()
        .post("/v1/auth/register")
        .then()
        .statusCode(400)
        .body("fields.message", hasItems("must not be blank", "size must be between 12 and 72"));
  }

  @Test
  void queryParameterMessagesAreUkrainian() {
    given()
        .header("Accept-Language", "uk")
        .queryParam("amenity", "x")
        .when()
        .get("/v1/api/hotels")
        .then()
        .statusCode(400)
        .body("fields.message", hasItem("Довжина має бути від 2 до 40."));
  }
}
