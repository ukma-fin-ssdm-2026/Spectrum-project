/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.room;

import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Amenities.AMENITIES;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.RoomAmenities.ROOM_AMENITIES;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Rooms.ROOMS;

import edu.ukma.ssdm.teamspectrum.config.AppConfig.DbConfig;
import edu.ukma.ssdm.teamspectrum.db.jooq.tables.records.RoomAmenitiesRecord;
import edu.ukma.ssdm.teamspectrum.db.jooq.tables.records.RoomsRecord;
import edu.ukma.ssdm.teamspectrum.logic.common.db.BookingAvailability;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.javamoney.moneta.Money;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.SortField;
import org.jooq.impl.DSL;

@ApplicationScoped
public class RoomRepositoryImpl implements RoomRepository {
  private final DbConfig dbConfig;

  @Inject
  public RoomRepositoryImpl(DbConfig dbConfig) {
    this.dbConfig = dbConfig;
  }

  @Override
  public Optional<RoomRecord> insert(DSLContext tx, UUID hotelId, CreateRoomCommand command) {
    return tx.insertInto(ROOMS)
        .set(ROOMS.ID, command.roomId())
        .set(ROOMS.HOTEL_ID, hotelId)
        .set(ROOMS.ROOM_NUMBER, command.roomNumber())
        .set(ROOMS.ROOM_TYPE, dbType(command.roomType()))
        .set(ROOMS.PRICE_PER_NIGHT, amount(command.pricePerNight()))
        .set(ROOMS.CURRENCY, command.pricePerNight().getCurrency().getCurrencyCode())
        .set(ROOMS.ROOM_STATUS, dbStatus(command.roomStatus()))
        .onConflict(ROOMS.HOTEL_ID, ROOMS.ROOM_NUMBER)
        .doNothing()
        .returning()
        .queryTimeout(dbConfig.queryTimeoutSeconds())
        .fetchOptional(RoomRepositoryImpl::toRoom);
  }

  @Override
  public RoomRecord update(DSLContext tx, RoomRecord room) {
    return toRoom(
        tx.update(ROOMS)
            .set(ROOMS.ROOM_NUMBER, room.roomNumber())
            .set(ROOMS.ROOM_TYPE, dbType(room.roomType()))
            .set(ROOMS.PRICE_PER_NIGHT, amount(room.pricePerNight()))
            .set(ROOMS.CURRENCY, room.pricePerNight().getCurrency().getCurrencyCode())
            .set(ROOMS.ROOM_STATUS, dbStatus(room.roomStatus()))
            .where(identifiedRoom(room.hotelId(), room.id()))
            .returning()
            .queryTimeout(dbConfig.queryTimeoutSeconds())
            .fetchSingle());
  }

  /** Lock the row and force older repeatable-read snapshots to retry before checking bookings. */
  @Override
  public Optional<RoomRecord> lockAndAdvanceBookingRevision(
      DSLContext tx, UUID hotelId, UUID roomId) {
    return advanceBookingRevision(tx, hotelId, roomId).map(RoomRepositoryImpl::toRoom);
  }

  @Override
  public Optional<BookingRoomSnapshot> lockForBooking(DSLContext tx, UUID hotelId, UUID roomId) {
    return advanceBookingRevision(tx, hotelId, roomId)
        .map(
            room ->
                new BookingRoomSnapshot(
                    room.getId(),
                    room.getRoomStatus() == dbStatus(RoomStatus.ACTIVE),
                    room.getPricePerNight(),
                    room.getCurrency()));
  }

  private Optional<RoomsRecord> advanceBookingRevision(DSLContext tx, UUID hotelId, UUID roomId) {
    return tx.update(ROOMS)
        .set(ROOMS.BOOKING_REVISION, ROOMS.BOOKING_REVISION.plus(1L))
        .where(identifiedRoom(hotelId, roomId))
        .returning()
        .queryTimeout(dbConfig.queryTimeoutSeconds())
        .fetchOptional();
  }

  @Override
  public boolean hasCurrentOrFutureBooking(DSLContext tx, UUID roomId, Instant now) {
    return tx.selectOne()
        .where(BookingAvailability.currentOrFuture(DSL.val(roomId), now))
        .queryTimeout(dbConfig.queryTimeoutSeconds())
        .fetchOptional()
        .isPresent();
  }

  @Override
  public boolean roomNumberInUse(DSLContext tx, UUID hotelId, UUID roomId, String roomNumber) {
    return tx.selectOne()
        .from(ROOMS)
        .where(
            ROOMS
                .HOTEL_ID
                .eq(hotelId)
                .and(ROOMS.ROOM_NUMBER.eq(roomNumber))
                .and(ROOMS.ID.ne(roomId)))
        .limit(1)
        .queryTimeout(dbConfig.queryTimeoutSeconds())
        .fetchOptional()
        .isPresent();
  }

  @Override
  public Optional<RoomRecord> findById(DSLContext tx, UUID hotelId, UUID roomId) {
    return tx.selectFrom(ROOMS)
        .where(identifiedRoom(hotelId, roomId))
        .queryTimeout(dbConfig.queryTimeoutSeconds())
        .fetchOptional(RoomRepositoryImpl::toRoom);
  }

  @Override
  public List<RoomRecord> findRooms(
      DSLContext tx,
      UUID hotelId,
      RoomSearchCriteria criteria,
      int offset,
      int limit,
      Instant now) {
    return tx.selectFrom(ROOMS)
        .where(matching(hotelId, criteria, now))
        .orderBy(sortField(criteria))
        .offset(offset)
        .limit(limit)
        .queryTimeout(dbConfig.queryTimeoutSeconds())
        .fetch(RoomRepositoryImpl::toRoom);
  }

  @Override
  public long countRooms(DSLContext tx, UUID hotelId, RoomSearchCriteria criteria, Instant now) {
    Long count =
        tx.selectCount()
            .from(ROOMS)
            .where(matching(hotelId, criteria, now))
            .queryTimeout(dbConfig.queryTimeoutSeconds())
            .fetchSingle(0, Long.class);
    return Objects.requireNonNull(count, "Room count query returned NULL");
  }

  @Override
  public Map<RoomType, Long> countRoomsByType(
      DSLContext tx, UUID hotelId, RoomSearchCriteria criteria, Instant now) {
    return tx.select(ROOMS.ROOM_TYPE, DSL.count())
        .from(ROOMS)
        .where(matching(hotelId, criteria, now))
        .groupBy(ROOMS.ROOM_TYPE)
        .queryTimeout(dbConfig.queryTimeoutSeconds())
        .fetch()
        .collect(
            Collectors.toMap(
                row -> RoomType.valueOf(row.value1().name()), row -> row.value2().longValue()));
  }

  @Override
  public Map<UUID, Set<String>> fetchAmenities(DSLContext tx, List<UUID> roomIds) {
    return tx.select(ROOM_AMENITIES.ROOM_ID, AMENITIES.NAME)
        .from(ROOM_AMENITIES)
        .join(AMENITIES)
        .on(ROOM_AMENITIES.AMENITY_ID.eq(AMENITIES.ID))
        .where(ROOM_AMENITIES.ROOM_ID.in(roomIds))
        .queryTimeout(dbConfig.queryTimeoutSeconds())
        .fetch()
        .collect(
            Collectors.groupingBy(
                row -> row.get(ROOM_AMENITIES.ROOM_ID),
                Collectors.mapping(row -> row.get(AMENITIES.NAME), Collectors.toSet())));
  }

  @Override
  public List<UUID> upsertAmenities(DSLContext tx, Set<String> names) {
    // Consistent ordering prevents bulk upserts from locking common amenities in opposite orders.
    var rows = names.stream().sorted().map(DSL::row).toList();
    return tx.insertInto(AMENITIES, AMENITIES.NAME)
        .valuesOfRows(rows)
        .onConflict(AMENITIES.NAME)
        .doUpdate()
        .set(AMENITIES.NAME, DSL.excluded(AMENITIES.NAME))
        .returning(AMENITIES.ID)
        .queryTimeout(dbConfig.queryTimeoutSeconds())
        .fetch(AMENITIES.ID);
  }

  @Override
  public void insertRoomAmenities(DSLContext tx, UUID roomId, UUID hotelId, List<UUID> amenityIds) {
    var joins =
        amenityIds.stream().map(id -> new RoomAmenitiesRecord(roomId, hotelId, id)).toList();
    tx.insertInto(ROOM_AMENITIES)
        .set(joins)
        .onConflict(ROOM_AMENITIES.ROOM_ID, ROOM_AMENITIES.AMENITY_ID)
        .doNothing()
        .queryTimeout(dbConfig.queryTimeoutSeconds())
        .execute();
  }

  @Override
  public void deleteRoomAmenities(DSLContext tx, UUID roomId, UUID hotelId) {
    tx.deleteFrom(ROOM_AMENITIES)
        .where(ROOM_AMENITIES.ROOM_ID.eq(roomId).and(ROOM_AMENITIES.HOTEL_ID.eq(hotelId)))
        .queryTimeout(dbConfig.queryTimeoutSeconds())
        .execute();
  }

  private static Condition identifiedRoom(UUID hotelId, UUID roomId) {
    return ROOMS.HOTEL_ID.eq(hotelId).and(ROOMS.ID.eq(roomId));
  }

  private static edu.ukma.ssdm.teamspectrum.db.jooq.enums.RoomType dbType(RoomType roomType) {
    return edu.ukma.ssdm.teamspectrum.db.jooq.enums.RoomType.valueOf(roomType.name());
  }

  private static edu.ukma.ssdm.teamspectrum.db.jooq.enums.RoomStatus dbStatus(
      RoomStatus roomStatus) {
    return edu.ukma.ssdm.teamspectrum.db.jooq.enums.RoomStatus.valueOf(roomStatus.name());
  }

  private static BigDecimal amount(Money money) {
    return money.getNumber().numberValueExact(BigDecimal.class);
  }

  private static RoomRecord toRoom(RoomsRecord room) {
    return new RoomRecord(
        room.getId(),
        room.getHotelId(),
        room.getRoomNumber(),
        RoomType.valueOf(room.getRoomType().name()),
        Money.of(room.getPricePerNight(), room.getCurrency()),
        RoomStatus.valueOf(room.getRoomStatus().name()),
        Set.of());
  }

  private static Condition matching(UUID hotelId, RoomSearchCriteria criteria, Instant now) {
    Condition condition = DSL.trueCondition();
    if (criteria.checkIn() != null) {
      condition =
          condition
              .and(ROOMS.ROOM_STATUS.eq(edu.ukma.ssdm.teamspectrum.db.jooq.enums.RoomStatus.ACTIVE))
              .and(
                  BookingAvailability.blocking(
                          ROOMS.ID, criteria.checkIn(), criteria.checkOut(), now)
                      .not());
    }
    if (hotelId != null) {
      condition = condition.and(ROOMS.HOTEL_ID.eq(hotelId));
    }
    if (criteria.roomType() != null) {
      condition =
          condition.and(
              ROOMS.ROOM_TYPE.eq(
                  edu.ukma.ssdm.teamspectrum.db.jooq.enums.RoomType.valueOf(
                      criteria.roomType().name())));
    }
    if (criteria.roomStatus() != null) {
      condition =
          condition.and(
              ROOMS.ROOM_STATUS.eq(
                  edu.ukma.ssdm.teamspectrum.db.jooq.enums.RoomStatus.valueOf(
                      criteria.roomStatus().name())));
    }
    if (criteria.minPrice() != null) {
      condition = condition.and(ROOMS.PRICE_PER_NIGHT.ge(criteria.minPrice()));
    }
    if (criteria.maxPrice() != null) {
      condition = condition.and(ROOMS.PRICE_PER_NIGHT.le(criteria.maxPrice()));
    }
    if (!criteria.amenities().isEmpty()) {
      condition =
          condition.and(
              DSL.selectCount()
                  .from(ROOM_AMENITIES)
                  .join(AMENITIES)
                  .on(ROOM_AMENITIES.AMENITY_ID.eq(AMENITIES.ID))
                  .where(ROOM_AMENITIES.ROOM_ID.eq(ROOMS.ID))
                  .and(AMENITIES.NAME.in(criteria.amenities()))
                  .asField()
                  .eq(criteria.amenities().size()));
    }
    return condition;
  }

  private static SortField<?> sortField(RoomSearchCriteria criteria) {
    Field<?> field =
        switch (criteria.sortBy()) {
          case ROOM_NUMBER -> ROOMS.ROOM_NUMBER;
          case PRICE_PER_NIGHT -> ROOMS.PRICE_PER_NIGHT;
          case null -> ROOMS.PRICE_PER_NIGHT;
        };
    return switch (criteria.order()) {
      case ASC -> field.asc();
      case DESC -> field.desc();
      case null -> field.asc();
    };
  }
}
