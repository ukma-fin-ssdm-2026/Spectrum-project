/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.room;

import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Amenities.AMENITIES;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Hotels.HOTELS;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.RoomAmenities.ROOM_AMENITIES;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Rooms.ROOMS;

import edu.ukma.ssdm.teamspectrum.config.AppConfig.DbConfig;
import edu.ukma.ssdm.teamspectrum.db.jooq.tables.records.RoomAmenitiesRecord;
import edu.ukma.ssdm.teamspectrum.db.jooq.tables.records.RoomsRecord;
import edu.ukma.ssdm.teamspectrum.logic.common.db.BookingAvailability;
import edu.ukma.ssdm.teamspectrum.logic.common.db.DBUtils;
import edu.ukma.ssdm.teamspectrum.logic.common.db.DatabaseTimeoutPredicate;
import edu.ukma.ssdm.teamspectrum.logic.common.db.RetryingTransactions;
import edu.ukma.ssdm.teamspectrum.logic.hotel.HotelRepositoryImpl;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.smallrye.faulttolerance.api.ExponentialBackoff;
import io.smallrye.faulttolerance.api.RetryWhen;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.eclipse.microprofile.faulttolerance.Retry;
import org.jooq.*;
import org.jooq.impl.DSL;

@ApplicationScoped
public class RoomRepositoryImpl implements RoomRepository {

  private final DSLContext dsl;
  private final DbConfig dbConfig;
  private final Clock clock;
  private final RetryingTransactions transactions;
  private final HotelRepositoryImpl hotels;

  @Inject
  @SuppressFBWarnings(
      value = "EI_EXPOSE_REP2",
      justification = "DSLContext is an intentionally shared injected database dependency.")
  public RoomRepositoryImpl(
      DSLContext dsl,
      DbConfig dbConfig,
      Clock clock,
      RetryingTransactions transactions,
      HotelRepositoryImpl hotels) {
    this.dsl = dsl;
    this.dbConfig = dbConfig;
    this.clock = clock;
    this.transactions = transactions;
    this.hotels = hotels;
  }

  private static RoomsRecord mkRoomsRecord(UUID hotelId, CreateRoomCommand request) {
    return mkRoomsRecord(
        hotelId,
        request.roomId(),
        request.roomNumber(),
        request.roomType(),
        request.pricePerNight(),
        request.roomStatus());
  }

  private static edu.ukma.ssdm.teamspectrum.db.jooq.enums.RoomType mkRoomType(RoomType roomType) {
    return edu.ukma.ssdm.teamspectrum.db.jooq.enums.RoomType.valueOf(roomType.name());
  }

  private static edu.ukma.ssdm.teamspectrum.db.jooq.enums.RoomStatus mkRoomStatus(
      RoomStatus roomStatus) {
    return edu.ukma.ssdm.teamspectrum.db.jooq.enums.RoomStatus.valueOf(roomStatus.name());
  }

  private static RoomsRecord mkRoomsRecord(
      UUID hotelId,
      UUID roomId,
      String roomNumber,
      RoomType roomType,
      org.javamoney.moneta.Money pricePerNight,
      RoomStatus roomStatus) {
    var record = new RoomsRecord();
    record.setId(roomId);
    record.setHotelId(hotelId);
    record.setRoomNumber(roomNumber);
    record.setRoomType(mkRoomType(roomType));
    record.setPricePerNight(pricePerNight.getNumber().numberValueExact(BigDecimal.class));
    record.setCurrency(pricePerNight.getCurrency().getCurrencyCode());
    record.setRoomStatus(mkRoomStatus(roomStatus));
    return record;
  }

  private static SelectConditionStep<Record1<UUID>> selectHotelById(
      DSLContext context, UUID hotelId) {
    return context.select(HOTELS.ID).from(HOTELS).where(HOTELS.ID.eq(hotelId));
  }

  @Override
  @Retry
  @ExponentialBackoff
  @RetryWhen(exception = DatabaseTimeoutPredicate.class)
  public RoomMutationResult create(UUID hotelId, CreateRoomCommand request) {
    var record = mkRoomsRecord(hotelId, request);
    return dsl.transactionResult(
        configuration -> {
          DSLContext tx = DSL.using(configuration);
          DBUtils.setTransactionTimeout(tx, dbConfig.transactionTimeout());
          var hotelExists =
              selectHotelById(tx, hotelId)
                  .forKeyShare()
                  .queryTimeout(dbConfig.queryTimeoutSeconds())
                  .fetchOptional()
                  .isPresent();
          if (!hotelExists) {
            return new RoomMutationResult.NotFound();
          }
          var inserted =
              tx.insertInto(ROOMS)
                  .set(record)
                  .onConflict(ROOMS.HOTEL_ID, ROOMS.ROOM_NUMBER)
                  .doNothing()
                  .returning()
                  .queryTimeout(dbConfig.queryTimeoutSeconds())
                  .fetchOptional();
          if (inserted.isEmpty()) {
            return new RoomMutationResult.RoomNumberConflict();
          }
          persistAmenities(tx, request.roomId(), hotelId, request.amenities());
          return new RoomMutationResult.Success(
              toRoom(inserted.orElseThrow(), request.amenities()));
        });
  }

  private void deleteRoomAmenities(DSLContext ctx, UUID roomId, UUID hotelId) {
    ctx.deleteFrom(ROOM_AMENITIES)
        .where(ROOM_AMENITIES.ROOM_ID.eq(roomId).and(ROOM_AMENITIES.HOTEL_ID.eq(hotelId)))
        .queryTimeout(dbConfig.queryTimeoutSeconds())
        .execute();
  }

  private RoomsRecord updateRoom(UpdateRoomCommand request, RoomsRecord old) {
    if (request.roomNumber() != null) {
      old.setRoomNumber(request.roomNumber());
    }
    if (request.roomType() != null) {
      old.setRoomType(mkRoomType(request.roomType()));
    }
    if (request.pricePerNight() != null) {
      old.setPricePerNight(request.pricePerNight().getNumber().numberValueExact(BigDecimal.class));
      old.setCurrency(request.pricePerNight().getCurrency().getCurrencyCode());
    }
    if (request.roomStatus() != null) {
      old.setRoomStatus(mkRoomStatus(request.roomStatus()));
    }
    return old;
  }

  @Override
  public RoomMutationResult update(UUID hotelId, UUID roomId, UpdateRoomCommand request) {
    try {
      return transactions.execute(
          tx -> updateInTransaction(tx, hotelId, roomId, request),
          RoomMutationResult.TemporarilyUnavailable::new);
    } catch (org.jooq.exception.DataAccessException failure) {
      if ("23505".equals(failure.sqlState())) {
        return new RoomMutationResult.RoomNumberConflict();
      }
      throw failure;
    }
  }

  private RoomMutationResult updateInTransaction(
      DSLContext tx, UUID hotelId, UUID roomId, UpdateRoomCommand request) {
    if (hotels.lockForBooking(tx, hotelId, false).isEmpty()) {
      return new RoomMutationResult.NotFound();
    }
    var existing = lockRowForBooking(tx, hotelId, roomId, false);
    if (existing.isEmpty()) {
      return new RoomMutationResult.NotFound();
    }

    var locked = existing.orElseThrow();
    Instant now = clock.instant();
    if (tx.selectOne()
        .where(BookingAvailability.currentOrFuture(DSL.val(roomId), now))
        .queryTimeout(dbConfig.queryTimeoutSeconds())
        .fetchOptional()
        .isPresent()) {
      return new RoomMutationResult.BookingConflict();
    }
    var recordToUpdate = updateRoom(request, locked);
    if (roomNumberInUse(tx, hotelId, roomId, recordToUpdate.getRoomNumber())) {
      return new RoomMutationResult.RoomNumberConflict();
    }

    var updated =
        tx.update(ROOMS)
            .set(ROOMS.ROOM_NUMBER, recordToUpdate.getRoomNumber())
            .set(ROOMS.ROOM_TYPE, recordToUpdate.getRoomType())
            .set(ROOMS.PRICE_PER_NIGHT, recordToUpdate.getPricePerNight())
            .set(ROOMS.CURRENCY, recordToUpdate.getCurrency())
            .set(ROOMS.ROOM_STATUS, recordToUpdate.getRoomStatus())
            .where(ROOMS.HOTEL_ID.eq(hotelId).and(ROOMS.ID.eq(roomId)))
            .returning()
            .queryTimeout(dbConfig.queryTimeoutSeconds())
            .fetchAny();
    assert updated != null;
    var room = updateAmenities(tx, hotelId, roomId, request.amenities(), updated);
    return new RoomMutationResult.Success(room);
  }

  private boolean roomNumberInUse(DSLContext tx, UUID hotelId, UUID roomId, String roomNumber) {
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

  private RoomRecord updateAmenities(
      DSLContext tx,
      UUID hotelId,
      UUID roomId,
      Set<String> requestedAmenities,
      RoomsRecord updated) {
    Set<String> amenities = requestedAmenities;
    if (amenities != null) {
      deleteRoomAmenities(tx, roomId, hotelId);
      persistAmenities(tx, roomId, hotelId, amenities);
    } else {
      amenities = fetchAmenities(tx, roomId);
    }
    return toRoom(updated, amenities);
  }

  @Override
  @Retry
  @ExponentialBackoff
  @RetryWhen(exception = DatabaseTimeoutPredicate.class)
  public RoomPage findPage(UUID hotelId, RoomSearchCriteria criteria, int offset, int limit) {
    Instant now = clock.instant();
    return dsl.transactionResult(
        configuration -> {
          DSLContext tx = DSL.using(configuration);
          DBUtils.setTransactionTimeout(tx, dbConfig.transactionTimeout());

          long count =
              tx.selectCount()
                  .from(selectMatchingRooms(tx, hotelId, criteria, now).asTable())
                  .queryTimeout(dbConfig.queryTimeoutSeconds())
                  .fetchOptional(0, Long.class)
                  .orElse(0L);
          List<RoomRecord> rooms =
              selectMatchingRooms(tx, hotelId, criteria, now)
                  .orderBy(sortField(criteria))
                  .offset(offset)
                  .limit(limit)
                  .queryTimeout(dbConfig.queryTimeoutSeconds())
                  .fetch(record -> toRoom(record, fetchAmenities(tx, record.getId())));

          java.util.Map<RoomType, Long> availableCounts = null;
          if (criteria.checkIn() != null) {
            availableCounts = new EnumMap<>(RoomType.class);
            for (RoomType type : RoomType.values()) {
              availableCounts.put(type, 0L);
            }
            var grouped =
                tx.select(ROOMS.ROOM_TYPE, DSL.count())
                    .from(ROOMS)
                    .where(matching(hotelId, criteria, now))
                    .groupBy(ROOMS.ROOM_TYPE)
                    .queryTimeout(dbConfig.queryTimeoutSeconds())
                    .fetch();
            for (var row : grouped) {
              availableCounts.put(RoomType.valueOf(row.value1().name()), row.value2().longValue());
            }
          }
          return new RoomPage(rooms, count, availableCounts);
        },
        Isolation.REPEATABLE_READ);
  }

  @Override
  @Retry
  @ExponentialBackoff
  @RetryWhen(exception = DatabaseTimeoutPredicate.class)
  public Optional<RoomRecord> findById(UUID hotelId, UUID roomId) {
    return findById(dsl, hotelId, roomId);
  }

  private SelectConditionStep<RoomsRecord> mkFindById(
      DSLContext context, UUID hotelId, UUID roomId) {
    return context.selectFrom(ROOMS).where(ROOMS.HOTEL_ID.eq(hotelId).and(ROOMS.ID.eq(roomId)));
  }

  public Optional<UUID> findHotelId(DSLContext tx, UUID roomId) {
    return tx.select(ROOMS.HOTEL_ID)
        .from(ROOMS)
        .where(ROOMS.ID.eq(roomId))
        .queryTimeout(dbConfig.queryTimeoutSeconds())
        .fetchOptional(ROOMS.HOTEL_ID);
  }

  /** Lock a room and advance its revision before exposing a booking snapshot. */
  public Optional<BookingRoomSnapshot> lockForBooking(
      DSLContext tx, UUID hotelId, UUID roomId, boolean skipLocked) {
    return lockRowForBooking(tx, hotelId, roomId, skipLocked)
        .map(
            room ->
                new BookingRoomSnapshot(
                    room.getId(),
                    room.getRoomStatus()
                        == edu.ukma.ssdm.teamspectrum.db.jooq.enums.RoomStatus.ACTIVE,
                    room.getPricePerNight(),
                    room.getCurrency()));
  }

  private Optional<RoomsRecord> lockRowForBooking(
      DSLContext tx, UUID hotelId, UUID roomId, boolean skipLocked) {
    var query = mkFindById(tx, hotelId, roomId).forUpdate();
    var room =
        skipLocked
            ? query.skipLocked().queryTimeout(dbConfig.queryTimeoutSeconds()).fetchOptional()
            : query.queryTimeout(dbConfig.queryTimeoutSeconds()).fetchOptional();
    room.ifPresent(
        locked -> {
          tx.update(ROOMS)
              .set(ROOMS.BOOKING_REVISION, ROOMS.BOOKING_REVISION.plus(1L))
              .where(ROOMS.ID.eq(roomId))
              .queryTimeout(dbConfig.queryTimeoutSeconds())
              .execute();
          locked.setBookingRevision(locked.getBookingRevision() + 1L);
        });
    return room;
  }

  public record BookingRoomSnapshot(
      UUID roomId, boolean active, BigDecimal pricePerNight, String currency) {}

  private static SelectConditionStep<RoomsRecord> selectMatchingRooms(
      DSLContext context, UUID hotelId, RoomSearchCriteria criteria, Instant now) {
    return context.selectFrom(ROOMS).where(matching(hotelId, criteria, now));
  }

  private Optional<RoomRecord> findById(DSLContext ctx, UUID hotelId, UUID roomId) {
    return mkFindById(ctx, hotelId, roomId)
        .queryTimeout(dbConfig.queryTimeoutSeconds())
        .fetchOptional(record -> toRoom(record, fetchAmenities(ctx, roomId)));
  }

  private Optional<RoomRecord> findByIdForUpdate(DSLContext ctx, UUID hotelId, UUID roomId) {
    return mkFindById(ctx, hotelId, roomId)
        .forUpdate()
        .queryTimeout(dbConfig.queryTimeoutSeconds())
        .fetchOptional(record -> toRoom(record, fetchAmenities(ctx, roomId)));
  }

  private Set<String> fetchAmenities(DSLContext context, UUID roomId) {
    return context
        .select(AMENITIES.NAME)
        .from(ROOM_AMENITIES)
        .join(AMENITIES)
        .on(ROOM_AMENITIES.AMENITY_ID.eq(AMENITIES.ID))
        .where(ROOM_AMENITIES.ROOM_ID.eq(roomId))
        .queryTimeout(dbConfig.queryTimeoutSeconds())
        .fetchSet(AMENITIES.NAME);
  }

  private void persistAmenities(DSLContext context, UUID roomId, UUID hotelId, Set<String> names) {
    if (names.isEmpty()) {
      return;
    }
    var amenityRows = names.stream().map(DSL::row).toList();
    var amenities =
        context
            .insertInto(AMENITIES, AMENITIES.NAME)
            .valuesOfRows(amenityRows)
            .onConflict(AMENITIES.NAME)
            .doUpdate()
            .set(AMENITIES.NAME, DSL.excluded(AMENITIES.NAME))
            .returning(AMENITIES.ID)
            .queryTimeout(dbConfig.queryTimeoutSeconds())
            .fetch(AMENITIES.ID);
    var joins = amenities.stream().map(id -> new RoomAmenitiesRecord(roomId, hotelId, id)).toList();
    context
        .insertInto(ROOM_AMENITIES)
        .set(joins)
        .onConflict(ROOM_AMENITIES.ROOM_ID, ROOM_AMENITIES.AMENITY_ID)
        .doNothing()
        .queryTimeout(dbConfig.queryTimeoutSeconds())
        .execute();
  }

  private static RoomRecord toRoom(RoomsRecord record, Set<String> amenities) {
    return new RoomRecord(
        record.getId(),
        record.getHotelId(),
        record.getRoomNumber(),
        RoomType.valueOf(record.getRoomType().getLiteral()),
        org.javamoney.moneta.Money.of(record.getPricePerNight(), record.getCurrency()),
        RoomStatus.valueOf(record.getRoomStatus().getLiteral()),
        amenities);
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
