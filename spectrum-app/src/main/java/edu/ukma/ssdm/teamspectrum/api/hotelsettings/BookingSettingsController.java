/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.hotelsettings;

import edu.ukma.ssdm.teamspectrum.api.common.ServiceUnavailableResponse;
import edu.ukma.ssdm.teamspectrum.api.common.parse.ParseResponses;
import edu.ukma.ssdm.teamspectrum.api.common.parse.ParseResult;
import edu.ukma.ssdm.teamspectrum.logic.auth.Role;
import edu.ukma.ssdm.teamspectrum.logic.hotelsettings.HotelBookingSettings;
import edu.ukma.ssdm.teamspectrum.logic.hotelsettings.HotelBookingSettingsResult;
import edu.ukma.ssdm.teamspectrum.logic.hotelsettings.HotelBookingSettingsService;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.RequestBody;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

@Path("v1/api/hotels/{hotelId}/booking-settings")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed(Role.Values.ADMIN)
@Tag(name = "Booking settings")
@APIResponse(responseCode = "400", description = "Invalid duration, check-in time or time zone")
@APIResponse(responseCode = "401", description = "Login required")
@APIResponse(responseCode = "403", description = "Administrator role required")
@APIResponse(responseCode = "404", description = "Hotel not found")
@APIResponse(responseCode = "503", description = "Hotel settings temporarily unavailable")
public class BookingSettingsController {
  private final HotelBookingSettingsService service;
  private final BookingSettingsFactory factory;

  @Inject
  public BookingSettingsController(
      HotelBookingSettingsService service, BookingSettingsFactory factory) {
    this.service = service;
    this.factory = factory;
  }

  @GET
  @Operation(summary = "Fetch hotel booking settings")
  @APIResponse(
      responseCode = "200",
      description = "Hotel booking policy",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON,
              schema = @Schema(implementation = BookingSettings.class)))
  public Response get(@PathParam("hotelId") UUID hotelId) {
    return response(service.findByHotelId(hotelId));
  }

  @PUT
  @Operation(summary = "Replace hotel booking settings")
  @APIResponse(
      responseCode = "200",
      description = "Hotel booking policy",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON,
              schema = @Schema(implementation = BookingSettings.class)))
  public Response update(
      @PathParam("hotelId") UUID hotelId, @RequestBody(required = true) BookingSettings request) {
    return switch (factory.create(request)) {
      case ParseResult.Valid<HotelBookingSettings> valid ->
          response(service.update(hotelId, valid.value()));
      case ParseResult.Invalid<HotelBookingSettings> invalid ->
          ParseResponses.badRequest(invalid.issues());
    };
  }

  private Response response(HotelBookingSettingsResult result) {
    return switch (result) {
      case HotelBookingSettingsResult.Success success ->
          Response.ok(factory.toApi(success.settings())).build();
      case HotelBookingSettingsResult.NotFound ignored ->
          Response.status(Response.Status.NOT_FOUND).build();
      case HotelBookingSettingsResult.TemporarilyUnavailable ignored ->
          ServiceUnavailableResponse.retryLater();
    };
  }
}
