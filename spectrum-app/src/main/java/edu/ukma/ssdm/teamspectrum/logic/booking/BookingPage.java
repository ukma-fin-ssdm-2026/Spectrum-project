/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

import java.util.List;

public record BookingPage(List<BookingRecord> bookings, long total) {
  public BookingPage {
    bookings = List.copyOf(bookings);
  }
}
