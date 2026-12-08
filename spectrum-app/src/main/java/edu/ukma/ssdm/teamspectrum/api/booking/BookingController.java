/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.booking;

import edu.ukma.ssdm.teamspectrum.api.common.ServiceUnavailableResponse;
import edu.ukma.ssdm.teamspectrum.api.common.page.PaginationParams;
import edu.ukma.ssdm.teamspectrum.api.common.parse.ParseResponses;
import edu.ukma.ssdm.teamspectrum.api.common.parse.ParseResult;
import edu.ukma.ssdm.teamspectrum.logic.auth.Role;
import edu.ukma.ssdm.teamspectrum.logic.booking.BookingActor;
import edu.ukma.ssdm.teamspectrum.logic.booking.BookingLookupResult;
import edu.ukma.ssdm.teamspectrum.logic.booking.BookingMutationResult;
import edu.ukma.ssdm.teamspectrum.logic.booking.BookingPageResult;
import edu.ukma.ssdm.teamspectrum.logic.booking.BookingService;
import edu.ukma.ssdm.teamspectrum.logic.booking.BookingStatus;
import edu.ukma.ssdm.teamspectrum.logic.booking.CancelBookingCommand;
import edu.ukma.ssdm.teamspectrum.logic.booking.CreateBookingCommand;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotAuthorizedException;
import jakarta.ws.rs.NotSupportedException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.UUID;
import org.eclipse.microprofile.jwt.JsonWebToken;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.RequestBody;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

@Path("v1/api/bookings")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed({Role.Values.CLIENT, Role.Values.WORKER})
@Tag(name = "Bookings", description = "Booking requests, approval, and cancellation")
@APIResponse(responseCode = "401", description = "Login required")
@APIResponse(
    responseCode = "403",
    description = "Insufficient permissions or another client's booking")
@APIResponse(
    responseCode = "503",
    description = "Inventory temporarily unavailable; retry the request")
public class BookingController {
  private final BookingService service;
  private final JsonWebToken token;
  private final BookingCommandFactory commands;
  private final BookingActorFactory actors;
  private final BookingSearchCriteriaFactory searches;

  @Inject
  public BookingController(
      BookingService service,
      JsonWebToken token,
      BookingCommandFactory commands,
      BookingActorFactory actors,
      BookingSearchCriteriaFactory searches) {
    this.service = service;
    this.token = token;
    this.commands = commands;
    this.actors = actors;
    this.searches = searches;
  }

  @POST
  @RolesAllowed(Role.Values.CLIENT)
  @Operation(
      summary = "Request a booking",
      description =
          "Clients can request an active, available room for a future stay. "
              + "The booking starts in PENDING status and holds the room for the requested dates.")
  @APIResponse(responseCode = "400", description = "Invalid request or stay dates")
  @APIResponse(responseCode = "404", description = "Hotel or room not found")
  @APIResponse(
      responseCode = "409",
      description = "Room is inactive or unavailable, or check-in time has been reached")
  @APIResponse(responseCode = "415", description = "Content-Type must be application/json")
  @APIResponse(
      responseCode = "201",
      description = "Booking created with price and policy snapshots",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON,
              schema = @Schema(implementation = Booking.class)))
  public Response create(@RequestBody(required = true) CreateBooking request) {
    return switch (commands.create(request)) {
      case ParseResult.Valid<CreateBookingCommand> valid ->
          mutation(service.create(actor().userId(), valid.value()), Response.Status.CREATED);
      case ParseResult.Invalid<CreateBookingCommand> invalid ->
          ParseResponses.badRequest(invalid.issues());
    };
  }

  @GET
  @Operation(
      summary = "List bookings",
      description =
          "Clients see their own bookings. Workers see all bookings. "
              + "Results are paginated and can be filtered by hotel and booking status.")
  @APIResponse(responseCode = "400", description = "Invalid filter or pagination parameter")
  @APIResponse(
      responseCode = "200",
      description = "Paginated bookings",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON,
              schema = @Schema(implementation = BookingPageResponse.class)))
  public Response list(
      @QueryParam("hotelId") UUID hotelId,
      @QueryParam("status") BookingStatus status,
      @BeanParam PaginationParams pagination) {
    return switch (searches.create(hotelId, status, pagination)) {
      case ParseResult.Invalid<BookingPageQuery> invalid ->
          ParseResponses.badRequest(invalid.issues());
      case ParseResult.Valid<BookingPageQuery> valid ->
          page(
              service.findPage(
                  actor(), valid.value().criteria(), valid.value().offset(), valid.value().limit()),
              pagination);
    };
  }

  private Response page(BookingPageResult result, PaginationParams pagination) {
    return switch (result) {
      case BookingPageResult.Success success ->
          Response.ok(
                  new BookingPageResponse(
                      success.page().bookings().stream().map(Booking::from).toList(),
                      success.page().total(),
                      pagination))
              .build();
      case BookingPageResult.TemporarilyUnavailable ignored ->
          ServiceUnavailableResponse.retryLater();
    };
  }

  @GET
  @Path("/{bookingId}")
  @Operation(
      summary = "Get a booking",
      description = "Clients can read their own bookings. Workers can read any booking.")
  @APIResponse(responseCode = "404", description = "Booking not found")
  @APIResponse(
      responseCode = "200",
      description = "Booking details",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON,
              schema = @Schema(implementation = Booking.class)))
  public Response get(@PathParam("bookingId") UUID bookingId) {
    return switch (service.findById(bookingId, actor())) {
      case BookingLookupResult.Found found -> Response.ok(Booking.from(found.booking())).build();
      case BookingLookupResult.NotFound ignored ->
          Response.status(Response.Status.NOT_FOUND).build();
      case BookingLookupResult.Forbidden ignored ->
          Response.status(Response.Status.FORBIDDEN).build();
      case BookingLookupResult.TemporarilyUnavailable ignored ->
          ServiceUnavailableResponse.retryLater();
    };
  }

  @PUT
  @Path("/{bookingId}")
  @RolesAllowed(Role.Values.WORKER)
  @Operation(
      summary = "Approve a booking",
      description =
          "Workers can change an unexpired PENDING booking to APPROVED. "
              + "Repeating approval returns the existing approved booking. "
              + "Send Content-Type: application/json with an empty body.")
  @APIResponse(responseCode = "404", description = "Booking not found")
  @APIResponse(
      responseCode = "409",
      description = "The booking is cancelled or its approval deadline has passed")
  @APIResponse(responseCode = "415", description = "Content-Type must be application/json")
  @APIResponse(
      responseCode = "200",
      description = "Booking approved or already approved",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON,
              schema = @Schema(implementation = Booking.class)))
  public Response approve(@PathParam("bookingId") UUID bookingId, @Context HttpHeaders headers) {
    requireJsonContentType(headers);
    return mutation(service.approve(bookingId), Response.Status.OK);
  }

  @DELETE
  @Path("/{bookingId}")
  @Operation(
      summary = "Cancel a booking",
      description =
          "Clients can cancel their own PENDING or APPROVED bookings before check-in. "
              + "Workers can cancel those bookings at any time. Cancellation releases the room "
              + "and keeps the booking record with status CANCELLED. Repeating cancellation "
              + "returns the existing cancelled booking. Send Content-Type: application/json "
              + "with or without a body.")
  @APIResponse(responseCode = "400", description = "Invalid JSON or reason exceeds 1000 characters")
  @APIResponse(responseCode = "404", description = "Booking not found")
  @APIResponse(responseCode = "409", description = "The client has reached the check-in cutoff")
  @APIResponse(responseCode = "415", description = "Content-Type must be application/json")
  @APIResponse(
      responseCode = "200",
      description = "Booking cancelled or already cancelled",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON,
              schema = @Schema(implementation = Booking.class)))
  public Response cancel(
      @PathParam("bookingId") UUID bookingId,
      @Context HttpHeaders headers,
      @RequestBody(
              description = "Optional cancellation reason of up to 1000 characters",
              required = false,
              content =
                  @Content(
                      mediaType = MediaType.APPLICATION_JSON,
                      schema = @Schema(implementation = CancelBooking.class)))
          CancelBooking request) {
    requireJsonContentType(headers);
    return switch (commands.cancel(request)) {
      case ParseResult.Valid<CancelBookingCommand> valid ->
          mutation(service.cancel(bookingId, actor(), valid.value()), Response.Status.OK);
      case ParseResult.Invalid<CancelBookingCommand> invalid ->
          ParseResponses.badRequest(invalid.issues());
    };
  }

  private static void requireJsonContentType(HttpHeaders headers) {
    MediaType mediaType = headers.getMediaType();
    if (mediaType == null || !MediaType.APPLICATION_JSON_TYPE.isCompatible(mediaType)) {
      throw new NotSupportedException("Content-Type must be application/json");
    }
  }

  private BookingActor actor() {
    return switch (actors.create(token.getSubject(), token.getGroups())) {
      case ParseResult.Valid<BookingActor> valid -> valid.value();
      case ParseResult.Invalid<BookingActor> ignored ->
          throw new NotAuthorizedException("Invalid token subject");
    };
  }

  private Response mutation(BookingMutationResult result, Response.Status successStatus) {
    return switch (result) {
      case BookingMutationResult.Success success ->
          Response.status(successStatus).entity(Booking.from(success.booking())).build();
      case BookingMutationResult.NotFound ignored ->
          Response.status(Response.Status.NOT_FOUND).build();
      case BookingMutationResult.Conflict ignored ->
          Response.status(Response.Status.CONFLICT).build();
      case BookingMutationResult.Forbidden ignored ->
          Response.status(Response.Status.FORBIDDEN).build();
      case BookingMutationResult.TemporarilyUnavailable ignored ->
          ServiceUnavailableResponse.retryLater();
    };
  }
}
