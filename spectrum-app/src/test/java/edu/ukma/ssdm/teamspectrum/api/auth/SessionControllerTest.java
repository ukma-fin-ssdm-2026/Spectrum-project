/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.auth;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;

import edu.ukma.ssdm.teamspectrum.api.ControllerTestProfile;
import edu.ukma.ssdm.teamspectrum.config.AppConfig.JwtConfig;
import edu.ukma.ssdm.teamspectrum.logic.auth.Role;
import edu.ukma.ssdm.teamspectrum.logic.auth.TokenFactory;
import edu.ukma.ssdm.teamspectrum.logic.auth.TokenFactoryImpl;
import edu.ukma.ssdm.teamspectrum.logic.auth.User;
import edu.ukma.ssdm.teamspectrum.logic.common.PositiveDuration;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestProfile(SessionControllerTest.SessionTestProfile.class)
@Tag("integration")
class SessionControllerTest {
  static final String jwtSecret = "test-secret-for-session-controller-0123456789";
  final String sessionPath = "/v1/api/session";
  TokenFactory tokenFactory =
      new TokenFactoryImpl(
          new JwtConfig(jwtSecret, "spectrum-app", new PositiveDuration(Duration.ofMinutes(15))));

  public static class SessionTestProfile extends ControllerTestProfile {
    @Override
    public Map<String, String> getConfigOverrides() {
      var overrides = new java.util.HashMap<>(super.getConfigOverrides());
      overrides.put("DB_URL", "jdbc:postgresql://127.0.0.1:1/session_controller_test");
      overrides.put("JWT_SECRET", jwtSecret);
      return overrides;
    }
  }

  @Test
  void getSessionReturnsEmailAndRoleOfLoggedInUser() {
    given()
        .cookie(AuthController.authTokenName, token("worker@example.com", Role.WORKER))
        .when()
        .get(sessionPath)
        .then()
        .statusCode(200)
        .body("email", equalTo("worker@example.com"))
        .body("role", equalTo("WORKER"));
  }

  @Test
  void getSessionReturnsUnauthorizedWithoutToken() {
    given().when().get(sessionPath).then().statusCode(401);
  }

  @Test
  void getSessionReturnsUnauthorizedForTokenSignedWithAnotherSecret() {
    var foreign =
        new TokenFactoryImpl(
            new JwtConfig(
                "another-secret-of-the-same-length-0123456789",
                "spectrum-app",
                new PositiveDuration(Duration.ofMinutes(15))));
    var user = new User(UUID.randomUUID(), "worker@example.com", "hash", Role.ADMIN);

    given()
        .cookie(AuthController.authTokenName, foreign.create(user).value())
        .when()
        .get(sessionPath)
        .then()
        .statusCode(401);
  }

  @Test
  void deleteSessionExpiresAuthCookieOnTokenPath() {
    given()
        .when()
        .delete(sessionPath)
        .then()
        .statusCode(204)
        .header("Set-Cookie", containsString(AuthController.authTokenName + "="))
        .header("Set-Cookie", containsString("Max-Age=0"))
        .header("Set-Cookie", containsString("Path=" + AuthController.tokenPath));
  }

  private String token(String email, Role role) {
    return tokenFactory.create(new User(UUID.randomUUID(), email, "hash", role)).value();
  }
}
