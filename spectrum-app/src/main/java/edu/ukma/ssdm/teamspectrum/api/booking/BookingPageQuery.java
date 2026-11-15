/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.booking;

import edu.ukma.ssdm.teamspectrum.logic.booking.BookingSearchCriteria;

public record BookingPageQuery(BookingSearchCriteria criteria, int offset, int limit) {}
