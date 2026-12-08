/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.room;

import java.util.List;
import java.util.Map;

public record RoomPage(
    List<RoomRecord> items, long totalItems, Map<RoomType, Long> availableCountsByType) {
  public RoomPage {
    items = List.copyOf(items);
    availableCountsByType =
        availableCountsByType == null ? null : Map.copyOf(availableCountsByType);
  }

  public RoomPage(List<RoomRecord> items, long totalItems) {
    this(items, totalItems, null);
  }
}
