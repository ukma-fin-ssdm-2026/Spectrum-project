/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

public sealed interface BookingExpirationResult {
  record Success(int expired) implements BookingExpirationResult {}

  record TemporarilyUnavailable(int expired) implements BookingExpirationResult {}
}
