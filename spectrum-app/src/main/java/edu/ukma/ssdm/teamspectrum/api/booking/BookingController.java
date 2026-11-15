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
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotAuthorizedException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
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
@Tag(name = "Bookings", description = "Booking requests and worker approval")
@APIResponse(responseCode = "400", description = "Invalid request or stay dates")
@APIResponse(responseCode = "401", description = "Login required")
@APIResponse(
    responseCode = "403",
    description = "Insufficient permissions or another client's booking")
@APIResponse(responseCode = "404", description = "Booking or room not found")
@APIResponse(responseCode = "409", description = "Booking state or room availability conflict")
@APIResponse(responseCode = "415", description = "Booking writes require application/json")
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
  @Operation(summary = "Request a booking")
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
  @Operation(summary = "List own bookings or, for workers, all bookings")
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
  @Operation(summary = "Fetch an own booking or any booking for workers")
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

  @POST
  @Path("/{bookingId}/approve")
  @RolesAllowed(Role.Values.WORKER)
  @Operation(summary = "Approve a pending booking")
  @APIResponse(
      responseCode = "200",
      description = "Booking approved or already approved",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON,
              schema = @Schema(implementation = Booking.class)))
  public Response approve(@PathParam("bookingId") UUID bookingId) {
    return mutation(service.approve(bookingId), Response.Status.OK);
  }

  @POST
  @Path("/{bookingId}/cancel")
  @Operation(summary = "Cancel an own booking before check-in or any booking for workers")
  @APIResponse(
      responseCode = "200",
      description = "Booking cancelled or already cancelled",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON,
              schema = @Schema(implementation = Booking.class)))
  public Response cancel(
      @PathParam("bookingId") UUID bookingId,
      @RequestBody(
              required = false,
              content =
                  @Content(
                      mediaType = MediaType.APPLICATION_JSON,
                      schema = @Schema(implementation = CancelBooking.class)))
          CancelBooking request) {
    return switch (commands.cancel(request)) {
      case ParseResult.Valid<CancelBookingCommand> valid ->
          mutation(service.cancel(bookingId, actor(), valid.value()), Response.Status.OK);
      case ParseResult.Invalid<CancelBookingCommand> invalid ->
          ParseResponses.badRequest(invalid.issues());
    };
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
