/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.hotelsettings;

import static edu.ukma.ssdm.teamspectrum.db.jooq.tables.Hotels.HOTELS;

import edu.ukma.ssdm.teamspectrum.db.jooq.tables.records.HotelsRecord;
import edu.ukma.ssdm.teamspectrum.logic.common.db.RetryingTransactions;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.UUID;
import org.jooq.DSLContext;

@ApplicationScoped
public class HotelBookingSettingsRepositoryImpl implements HotelBookingSettingsRepository {
  private final RetryingTransactions transactions;

  @Inject
  public HotelBookingSettingsRepositoryImpl(RetryingTransactions transactions) {
    this.transactions = transactions;
  }

  public HotelBookingSettingsResult findByHotelId(UUID hotelId) {
    return transactions.execute(
        tx -> findInTransaction(tx, hotelId),
        HotelBookingSettingsResult.TemporarilyUnavailable::new);
  }

  private static HotelBookingSettingsResult findInTransaction(DSLContext tx, UUID hotelId) {
    var row = tx.selectFrom(HOTELS).where(HOTELS.ID.eq(hotelId)).fetchOne();
    return row == null
        ? new HotelBookingSettingsResult.NotFound()
        : new HotelBookingSettingsResult.Success(settings(row));
  }

  public HotelBookingSettingsResult update(UUID hotelId, HotelBookingSettings settings) {
    return transactions.execute(
        tx -> updateInTransaction(tx, hotelId, settings),
        HotelBookingSettingsResult.TemporarilyUnavailable::new);
  }

  private static HotelBookingSettingsResult updateInTransaction(
      DSLContext tx, UUID hotelId, HotelBookingSettings settings) {
    if (tx.selectFrom(HOTELS).where(HOTELS.ID.eq(hotelId)).forUpdate().fetchOptional().isEmpty())
      return new HotelBookingSettingsResult.NotFound();
    tx.update(HOTELS)
        .set(HOTELS.PENDING_BOOKING_EXPIRATION_SECONDS, settings.pendingBookingExpirationSeconds())
        .set(HOTELS.CHECK_IN_TIME, settings.checkInTime())
        .set(HOTELS.CHECK_OUT_TIME, settings.checkOutTime())
        .set(HOTELS.TIME_ZONE, settings.timeZone())
        .where(HOTELS.ID.eq(hotelId))
        .execute();
    return new HotelBookingSettingsResult.Success(settings);
  }

  private static HotelBookingSettings settings(HotelsRecord row) {
    return new HotelBookingSettings(
        row.getPendingBookingExpirationSeconds(),
        row.getCheckInTime(),
        row.getCheckOutTime(),
        row.getTimeZone());
  }
}
