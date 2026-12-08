/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

public sealed interface BookingPageResult {
  record Success(BookingPage page) implements BookingPageResult {}

  record TemporarilyUnavailable() implements BookingPageResult {}
}
