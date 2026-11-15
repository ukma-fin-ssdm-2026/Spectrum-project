/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

import java.util.UUID;

public interface BookingService {
  BookingMutationResult create(UUID clientId, CreateBookingCommand command);

  BookingMutationResult approve(UUID bookingId);

  BookingMutationResult cancel(UUID bookingId, BookingActor actor, CancelBookingCommand command);

  BookingLookupResult findById(UUID bookingId, BookingActor actor);

  BookingPageResult findPage(
      BookingActor actor, BookingSearchCriteria criteria, int offset, int limit);

  BookingExpirationResult expireDueBookings(int batchSize);
}
