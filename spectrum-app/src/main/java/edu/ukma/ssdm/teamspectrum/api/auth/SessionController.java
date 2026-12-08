/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.auth;

import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.NewCookie;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.jwt.JsonWebToken;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

/**
 * The auth cookie is HttpOnly, so the web client cannot read it: it asks this endpoint who is
 * logged in, and deletes the session here to log out. The path is under {@link
 * AuthController#tokenPath}, because the browser sends the cookie only there.
 */
@Path("v1/api/session")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Authentication", description = "Account registration and login")
public class SessionController {
  private final JsonWebToken jwt;

  @Inject
  public SessionController(JsonWebToken jwt) {
    this.jwt = jwt;
  }

  @GET
  @Authenticated
  @Operation(summary = "Get the logged-in user")
  @APIResponse(
      responseCode = "200",
      description = "The user of the auth cookie",
      content = @Content(schema = @Schema(implementation = SessionResponse.class)))
  @APIResponse(responseCode = "401", description = "Not logged in")
  public SessionResponse current() {
    String role = jwt.getGroups().stream().findFirst().orElse(null);
    return new SessionResponse(jwt.getName(), role);
  }

  @DELETE
  @Operation(summary = "Log out", description = "Expires the auth cookie")
  @APIResponse(responseCode = "204", description = "Logged out")
  public Response logout() {
    NewCookie expired =
        new NewCookie.Builder(AuthController.authTokenName)
            .value("")
            .path(AuthController.tokenPath)
            .maxAge(0)
            .secure(true)
            .httpOnly(true)
            .sameSite(NewCookie.SameSite.LAX)
            .build();
    return Response.noContent().cookie(expired).build();
  }
}
