/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

public sealed interface BookingLookupResult {
  record Found(BookingRecord booking) implements BookingLookupResult {}

  record NotFound() implements BookingLookupResult {}

  record Forbidden() implements BookingLookupResult {}

  record TemporarilyUnavailable() implements BookingLookupResult {}
}
