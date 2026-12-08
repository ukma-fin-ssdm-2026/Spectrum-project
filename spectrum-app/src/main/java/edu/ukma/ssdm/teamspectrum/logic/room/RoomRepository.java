/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.room;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jooq.DSLContext;

public interface RoomRepository {
  Optional<RoomRecord> insert(DSLContext tx, UUID hotelId, CreateRoomCommand command);

  RoomRecord update(DSLContext tx, RoomRecord room);

  Optional<RoomRecord> lockAndAdvanceBookingRevision(DSLContext tx, UUID hotelId, UUID roomId);

  Optional<BookingRoomSnapshot> lockForBooking(DSLContext tx, UUID hotelId, UUID roomId);

  boolean hasCurrentOrFutureBooking(DSLContext tx, UUID roomId, Instant now);

  boolean roomNumberInUse(DSLContext tx, UUID hotelId, UUID roomId, String roomNumber);

  Optional<RoomRecord> findById(DSLContext tx, UUID hotelId, UUID roomId);

  List<RoomRecord> findRooms(
      DSLContext tx, UUID hotelId, RoomSearchCriteria criteria, int offset, int limit, Instant now);

  long countRooms(DSLContext tx, UUID hotelId, RoomSearchCriteria criteria, Instant now);

  Map<RoomType, Long> countRoomsByType(
      DSLContext tx, UUID hotelId, RoomSearchCriteria criteria, Instant now);

  Map<UUID, Set<String>> fetchAmenities(DSLContext tx, List<UUID> roomIds);

  List<UUID> findAmenityIds(DSLContext tx, Set<String> names);

  List<UUID> upsertAmenities(DSLContext tx, Set<String> names);

  void insertRoomAmenities(DSLContext tx, UUID roomId, UUID hotelId, List<UUID> amenityIds);

  void deleteRoomAmenities(DSLContext tx, UUID roomId, UUID hotelId);

  record BookingRoomSnapshot(
      UUID roomId, boolean active, BigDecimal pricePerNight, String currency) {}
}
