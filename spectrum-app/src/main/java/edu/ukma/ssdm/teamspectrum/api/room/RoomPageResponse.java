/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.room;

import edu.ukma.ssdm.teamspectrum.api.common.page.PageResponse;
import edu.ukma.ssdm.teamspectrum.api.common.page.PaginationParams;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(name = "RoomPageResponse", description = "A page of rooms")
public class RoomPageResponse extends PageResponse<Room> {
  private final Map<RoomType, Long> availableCountsByType;

  public RoomPageResponse(List<Room> items, long totalItems, PaginationParams params) {
    this(items, totalItems, params, null);
  }

  public RoomPageResponse(
      List<Room> items,
      long totalItems,
      PaginationParams params,
      Map<RoomType, Long> availableCountsByType) {
    super(items, totalItems, params);
    this.availableCountsByType =
        availableCountsByType == null ? null : Map.copyOf(availableCountsByType);
  }

  @com.fasterxml.jackson.annotation.JsonInclude(
      com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
  public Map<RoomType, Long> getAvailableCountsByType() {
    return availableCountsByType;
  }

  @Override
  public boolean equals(Object other) {
    return super.equals(other)
        && Objects.equals(availableCountsByType, ((RoomPageResponse) other).availableCountsByType);
  }

  @Override
  public int hashCode() {
    return Objects.hash(super.hashCode(), availableCountsByType);
  }
}
