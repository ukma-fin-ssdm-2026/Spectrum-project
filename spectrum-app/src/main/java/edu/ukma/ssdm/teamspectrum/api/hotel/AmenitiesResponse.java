/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.hotel;

import java.util.List;

public record AmenitiesResponse(List<String> items) {
  public AmenitiesResponse {
    items = List.copyOf(items);
  }
}
