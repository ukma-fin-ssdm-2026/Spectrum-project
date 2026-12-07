/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.hotel;

import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Amenities.AMENITIES;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Hotels.HOTELS;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.RoomAmenities.ROOM_AMENITIES;
import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Rooms.ROOMS;

import edu.ukma.ssdm.teamspectrum.config.AppConfig.DbConfig;
import edu.ukma.ssdm.teamspectrum.db.jooq.tables.records.HotelsRecord;
import edu.ukma.ssdm.teamspectrum.logic.common.db.BookingAvailability;
import edu.ukma.ssdm.teamspectrum.logic.common.db.DBUtils;
import edu.ukma.ssdm.teamspectrum.logic.common.db.DatabaseTimeoutPredicate;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.smallrye.faulttolerance.api.ExponentialBackoff;
import io.smallrye.faulttolerance.api.RetryWhen;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.eclipse.microprofile.faulttolerance.Retry;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.SortField;
import org.jooq.impl.DSL;

@ApplicationScoped
public class HotelRepositoryImpl implements HotelRepository {

  private final DSLContext dsl;
  private final DbConfig config;
  private final Clock clock;

  @Inject
  @SuppressFBWarnings(
      value = "EI_EXPOSE_REP2",
      justification = "DSLContext is an intentionally shared injected database dependency.")
  public HotelRepositoryImpl(DSLContext dsl, DbConfig config, Clock clock) {
    this.dsl = dsl;
    this.config = config;
    this.clock = clock;
  }

  @Override
  @Retry
  @ExponentialBackoff
  @RetryWhen(exception = DatabaseTimeoutPredicate.class)
  public List<HotelRecord> search(HotelSearchCriteria criteria, int offset, int limit) {
    return search(dsl, criteria, offset, limit, clock.instant());
  }

  private List<HotelRecord> search(
      DSLContext context, HotelSearchCriteria criteria, int offset, int limit, Instant now) {
    var rows =
        context
            .selectFrom(HOTELS)
            .where(matching(criteria, now))
            .orderBy(sortField(criteria))
            .offset(offset)
            .limit(limit)
            .queryTimeout(config.queryTimeoutSeconds())
            .fetch();
    if (rows.isEmpty()) {
      return List.of();
    }
    var ids = rows.stream().map(HotelsRecord::getId).collect(Collectors.toSet());
    return toHotels(rows, fetchAmenities(context, ids));
  }

  @Override
  @Retry
  @ExponentialBackoff
  @RetryWhen(exception = DatabaseTimeoutPredicate.class)
  public long count(HotelSearchCriteria criteria) {
    return count(dsl, criteria, clock.instant());
  }

  private long count(DSLContext context, HotelSearchCriteria criteria, Instant now) {
    return context
        .selectCount()
        .from(context.selectFrom(HOTELS).where(matching(criteria, now)).asTable())
        .queryTimeout(config.queryTimeoutSeconds())
        .fetchOptional(0, Long.class)
        .orElse(0L);
  }

  @Override
  @Retry
  @ExponentialBackoff
  @RetryWhen(exception = DatabaseTimeoutPredicate.class)
  public HotelSearchPage findPage(HotelSearchCriteria criteria, int offset, int limit) {
    Instant now = clock.instant();
    return dsl.transactionResult(
        configuration -> {
          DSLContext tx = DSL.using(configuration);
          DBUtils.setTransactionTimeout(tx, config.transactionTimeout());
          return new HotelSearchPage(
              search(tx, criteria, offset, limit, now), count(tx, criteria, now));
        },
        org.jooq.Isolation.REPEATABLE_READ);
  }

  @Override
  @Retry
  @ExponentialBackoff
  @RetryWhen(exception = DatabaseTimeoutPredicate.class)
  public Optional<HotelRecord> findById(UUID id) {
    return dsl.selectFrom(HOTELS)
        .where(HOTELS.ID.eq(id))
        .queryTimeout(config.queryTimeoutSeconds())
        .fetchOptional(record -> toHotel(record, fetchAmenities(id)));
  }

  @Override
  @Retry
  @ExponentialBackoff
  @RetryWhen(exception = DatabaseTimeoutPredicate.class)
  public Optional<HotelRecord> findByName(String name) {
    if (name == null) {
      return Optional.empty();
    }
    return dsl.selectFrom(HOTELS)
        .where(DSL.lower(HOTELS.NAME).eq(name.trim().toLowerCase()))
        .queryTimeout(config.queryTimeoutSeconds())
        .fetchOptional(record -> toHotel(record, fetchAmenities(record.getId())));
  }

  public boolean lockHotelForRoomMutation(DSLContext tx, UUID hotelId) {
    return tx.select(HOTELS.ID)
        .from(HOTELS)
        .where(HOTELS.ID.eq(hotelId))
        .forNoKeyUpdate()
        .queryTimeout(config.queryTimeoutSeconds())
        .fetchOptional()
        .isPresent();
  }

  public void lowerHotelPrice(DSLContext tx, UUID hotelId, BigDecimal roomPrice) {
    tx.update(HOTELS)
        .set(HOTELS.PRICE_PER_NIGHT, roomPrice)
        .where(HOTELS.ID.eq(hotelId))
        .and(HOTELS.PRICE_PER_NIGHT.isNull().or(HOTELS.PRICE_PER_NIGHT.gt(roomPrice)))
        .queryTimeout(config.queryTimeoutSeconds())
        .execute();
  }

  /** Lock booking settings while a booking transaction checks and changes inventory. */
  public Optional<BookingSettingsSnapshot> lockForBooking(DSLContext tx, UUID hotelId) {
    var row =
        tx.selectFrom(HOTELS)
            .where(HOTELS.ID.eq(hotelId))
            .forShare()
            .queryTimeout(config.queryTimeoutSeconds())
            .fetchOptional();
    return row.map(
        hotel ->
            new BookingSettingsSnapshot(
                hotel.getId(),
                hotel.getPendingBookingExpirationSeconds(),
                hotel.getCheckInTime(),
                hotel.getTimeZone()));
  }

  public record BookingSettingsSnapshot(
      UUID hotelId, long pendingBookingExpirationSeconds, LocalTime checkInTime, String timeZone) {}

  @Override
  @Retry
  @ExponentialBackoff
  @RetryWhen(exception = DatabaseTimeoutPredicate.class)
  public boolean add(HotelRecord hotel) {
    return dsl.transactionResult(
        configuration -> {
          DSLContext tx = DSL.using(configuration);
          DBUtils.setTransactionTimeout(tx, config.transactionTimeout());
          return tx.insertInto(HOTELS)
              .set(HOTELS.ID, hotel.id())
              .set(HOTELS.NAME, hotel.name())
              .set(HOTELS.CITY, hotel.address().city())
              .set(HOTELS.DISTRICT, hotel.address().district())
              .set(HOTELS.STREET, hotel.address().street())
              .set(HOTELS.BUILDING_NUMBER, hotel.address().buildingNumber())
              .set(HOTELS.PICTURE_URL, hotel.pictureUrl())
              .set(HOTELS.PRICE_PER_NIGHT, hotel.pricePerNight())
              .set(HOTELS.RATING, hotel.rating())
              .onConflictDoNothing()
              .returning()
              .queryTimeout(config.queryTimeoutSeconds())
              .fetchOptional()
              .isPresent();
        });
  }

  public Map<UUID, Set<String>> fetchAmenities(Set<UUID> hotelIds) {
    return fetchAmenities(dsl, hotelIds);
  }

  private Map<UUID, Set<String>> fetchAmenities(DSLContext context, Set<UUID> hotelIds) {
    return context
        .select(ROOMS.HOTEL_ID, AMENITIES.NAME)
        .from(ROOMS)
        .join(ROOM_AMENITIES)
        .on(ROOM_AMENITIES.ROOM_ID.eq(ROOMS.ID).and(ROOM_AMENITIES.HOTEL_ID.eq(ROOMS.HOTEL_ID)))
        .join(AMENITIES)
        .on(ROOM_AMENITIES.AMENITY_ID.eq(AMENITIES.ID))
        .where(ROOMS.HOTEL_ID.in(hotelIds))
        .queryTimeout(config.queryTimeoutSeconds())
        .fetch()
        .collect(
            Collectors.groupingBy(
                row -> row.get(ROOMS.HOTEL_ID),
                Collectors.mapping(row -> row.get(AMENITIES.NAME), Collectors.toSet())));
  }

  public Set<String> fetchAmenities(UUID hotelId) {
    return dsl
        .select(AMENITIES.NAME)
        .from(ROOMS)
        .join(ROOM_AMENITIES)
        .on(ROOM_AMENITIES.ROOM_ID.eq(ROOMS.ID).and(ROOM_AMENITIES.HOTEL_ID.eq(ROOMS.HOTEL_ID)))
        .join(AMENITIES)
        .on(ROOM_AMENITIES.AMENITY_ID.eq(AMENITIES.ID))
        .where(ROOMS.HOTEL_ID.eq(hotelId))
        .queryTimeout(config.queryTimeoutSeconds())
        .fetch()
        .stream()
        .map(r -> r.get(AMENITIES.NAME))
        .collect(Collectors.toSet());
  }

  private static Condition matching(HotelSearchCriteria criteria, Instant now) {
    Condition condition = DSL.trueCondition();
    if (criteria.location() != null) {
      String location = criteria.location().trim().toLowerCase();
      condition =
          condition.and(
              DSL.lower(HOTELS.CITY).eq(location).or(DSL.lower(HOTELS.DISTRICT).eq(location)));
    }
    if (criteria.checkIn() == null && criteria.minPrice() != null) {
      condition = condition.and(HOTELS.PRICE_PER_NIGHT.ge(criteria.minPrice()));
    }
    if (criteria.checkIn() == null && criteria.maxPrice() != null) {
      condition = condition.and(HOTELS.PRICE_PER_NIGHT.le(criteria.maxPrice()));
    }
    if (criteria.minRating() != null) {
      condition = condition.and(HOTELS.RATING.ge(criteria.minRating()));
    }
    if (criteria.maxRating() != null) {
      condition = condition.and(HOTELS.RATING.le(criteria.maxRating()));
    }
    if (criteria.checkIn() != null) {
      Condition roomMatches =
          ROOMS
              .HOTEL_ID
              .eq(HOTELS.ID)
              .and(ROOMS.ROOM_STATUS.eq(edu.ukma.ssdm.teamspectrum.db.jooq.enums.RoomStatus.ACTIVE))
              .and(
                  BookingAvailability.blocking(
                          ROOMS.ID, criteria.checkIn(), criteria.checkOut(), now)
                      .not());
      if (criteria.minPrice() != null) {
        roomMatches = roomMatches.and(ROOMS.PRICE_PER_NIGHT.ge(criteria.minPrice()));
      }
      if (criteria.maxPrice() != null) {
        roomMatches = roomMatches.and(ROOMS.PRICE_PER_NIGHT.le(criteria.maxPrice()));
      }
      if (!criteria.amenities().isEmpty()) {
        roomMatches =
            roomMatches.and(
                DSL.select(DSL.countDistinct(AMENITIES.ID))
                    .from(ROOM_AMENITIES)
                    .join(AMENITIES)
                    .on(ROOM_AMENITIES.AMENITY_ID.eq(AMENITIES.ID))
                    .where(ROOM_AMENITIES.ROOM_ID.eq(ROOMS.ID))
                    .and(ROOM_AMENITIES.HOTEL_ID.eq(ROOMS.HOTEL_ID))
                    .and(AMENITIES.NAME.in(criteria.amenities()))
                    .asField()
                    .eq(criteria.amenities().size()));
      }
      condition = condition.andExists(DSL.selectOne().from(ROOMS).where(roomMatches));
    } else if (!criteria.amenities().isEmpty()) {
      condition =
          condition.and(
              DSL.select(DSL.countDistinct(AMENITIES.ID))
                  .from(ROOMS)
                  .join(ROOM_AMENITIES)
                  .on(
                      ROOM_AMENITIES
                          .ROOM_ID
                          .eq(ROOMS.ID)
                          .and(ROOM_AMENITIES.HOTEL_ID.eq(ROOMS.HOTEL_ID)))
                  .join(AMENITIES)
                  .on(ROOM_AMENITIES.AMENITY_ID.eq(AMENITIES.ID))
                  .where(ROOMS.HOTEL_ID.eq(HOTELS.ID))
                  .and(AMENITIES.NAME.in(criteria.amenities()))
                  .asField()
                  .eq(criteria.amenities().size()));
    }
    return condition;
  }

  private static Field<?> sortField(HotelSortBy sortBy) {
    return switch (sortBy) {
      case RATING -> HOTELS.RATING;
      case PRICE_PER_NIGHT -> HOTELS.PRICE_PER_NIGHT;
      case null -> HOTELS.RATING;
    };
  }

  private static SortField<?> sortField(HotelSearchCriteria criteria) {
    Field<?> field = sortField(criteria.sortBy());
    return switch (criteria.order()) {
      case DESC -> field.desc();
      case ASC -> field.asc();
      case null -> field.desc();
    };
  }

  private static HotelRecord toHotel(HotelsRecord hotel, Set<String> amenities) {
    return new HotelRecord(
        hotel.getId(),
        hotel.getName(),
        new HotelAddress(
            hotel.getCity(), hotel.getDistrict(), hotel.getStreet(), hotel.getBuildingNumber()),
        hotel.getPictureUrl(),
        hotel.getPricePerNight(),
        hotel.getRating(),
        amenities != null ? amenities : Set.of());
  }

  private static List<HotelRecord> toHotels(
      List<HotelsRecord> records, Map<UUID, Set<String>> amenitiesByHotel) {
    if (records.isEmpty()) {
      return List.of();
    }
    return records.stream()
        .map(hotel -> toHotel(hotel, amenitiesByHotel.get(hotel.getId())))
        .toList();
  }
}
