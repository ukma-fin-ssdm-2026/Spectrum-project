/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.hotel;

import edu.ukma.ssdm.teamspectrum.api.common.error.ValidationError;
import edu.ukma.ssdm.teamspectrum.api.common.page.PageResponse;
import edu.ukma.ssdm.teamspectrum.api.common.page.PaginationParams;
import edu.ukma.ssdm.teamspectrum.logic.auth.Role;
import edu.ukma.ssdm.teamspectrum.logic.hotel.HotelMutationResult;
import edu.ukma.ssdm.teamspectrum.logic.hotel.HotelSearchPage;
import edu.ukma.ssdm.teamspectrum.logic.hotel.HotelService;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

@Path("v1/api/hotels")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Hotels", description = "Hotel management")
public class HotelController {
  private final HotelService hotelService;
  private final HotelFactory hotelFactory;
  private final HotelSearchCriteriaFactory searchCriteriaFactory;

  @Inject
  public HotelController(
      HotelService hotelService,
      HotelFactory hotelFactory,
      HotelSearchCriteriaFactory searchCriteriaFactory) {
    this.hotelService = hotelService;
    this.hotelFactory = hotelFactory;
    this.searchCriteriaFactory = searchCriteriaFactory;
  }

  @POST
  @Operation(summary = "Create a hotel", description = "Creates a new hotel")
  @APIResponse(
      responseCode = "201",
      description = "Hotel created",
      content = @Content(schema = @Schema(implementation = Hotel.class)))
  @APIResponse(
      responseCode = "400",
      description = "Validation failed",
      content = @Content(schema = @Schema(implementation = ValidationError.class)))
  @APIResponse(responseCode = "401", description = "Not authenticated")
  @APIResponse(
      responseCode = "403",
      description = "Only workers and administrators can create hotels")
  @APIResponse(responseCode = "409", description = "A hotel with this name already exists")
  @RolesAllowed({Role.Values.WORKER, Role.Values.ADMIN})
  public Response create(@Valid @NotNull CreateHotel request) {
    var hotel = hotelFactory.create(request);
    var result = hotelService.save(hotel);
    return switch (result) {
      case HotelMutationResult.Success success -> {
        var response = hotelFactory.create(success.hotel());
        yield Response.status(Response.Status.CREATED).entity(response).build();
      }
      case HotelMutationResult.NameConflict ignored ->
          Response.status(Response.Status.CONFLICT).build();
    };
  }

  @GET
  @Operation(summary = "Fetch all hotels", description = "Returns a paginated list of all hotels")
  @APIResponse(
      responseCode = "200",
      description = "Successful retrieval",
      content = @Content(schema = @Schema(implementation = HotelPageResponse.class)))
  @APIResponse(
      responseCode = "400",
      description = "Validation failed",
      content = @Content(schema = @Schema(implementation = ValidationError.class)))
  public Response getHotels(
      @BeanParam @Valid GetHotelsParams params, @BeanParam @Valid PaginationParams pagination) {
    HotelSearchPage result = hotelService.search(searchCriteriaFactory.create(params, pagination));
    List<Hotel> items = result.items().stream().map(hotelFactory::create).toList();
    return Response.ok(new PageResponse<>(items, result.totalItems(), pagination)).build();
  }

  @GET
  @Path("/amenities")
  @Operation(summary = "Fetch all amenities")
  public AmenitiesResponse getAmenities() {
    return new AmenitiesResponse(hotelService.listAmenities());
  }

  @GET
  @Path("/{hotelId}")
  @Operation(
      summary = "Fetch a hotel by ID",
      description = "Returns a single hotel by its unique identifier")
  @APIResponse(
      responseCode = "200",
      description = "Successful retrieval",
      content = @Content(schema = @Schema(implementation = Hotel.class)))
  @APIResponse(responseCode = "404", description = "Hotel not found")
  @APIResponse(
      responseCode = "400",
      description = "Validation failed",
      content = @Content(schema = @Schema(implementation = ValidationError.class)))
  public Response getHotel(@PathParam("hotelId") UUID hotelId) {
    return hotelService
        .findById(hotelId)
        .map(hotelFactory::create)
        .map(h -> Response.ok(h).build())
        .orElse(Response.status(Response.Status.NOT_FOUND).build());
  }
}
