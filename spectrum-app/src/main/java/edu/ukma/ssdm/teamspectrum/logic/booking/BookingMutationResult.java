/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

public sealed interface BookingMutationResult {
  record Success(BookingRecord booking) implements BookingMutationResult {}

  record NotFound() implements BookingMutationResult {}

  record Forbidden() implements BookingMutationResult {}

  record Conflict() implements BookingMutationResult {}

  record TemporarilyUnavailable() implements BookingMutationResult {}
}
