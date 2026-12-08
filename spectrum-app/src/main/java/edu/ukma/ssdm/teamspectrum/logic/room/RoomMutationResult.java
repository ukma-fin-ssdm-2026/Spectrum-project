/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.room;

public sealed interface RoomMutationResult
    permits RoomMutationResult.Success,
        RoomMutationResult.NotFound,
        RoomMutationResult.RoomNumberConflict,
        RoomMutationResult.BookingConflict,
        RoomMutationResult.UnknownAmenities,
        RoomMutationResult.TemporarilyUnavailable {
  record Success(RoomRecord room) implements RoomMutationResult {}

  record NotFound() implements RoomMutationResult {}

  record RoomNumberConflict() implements RoomMutationResult {}

  record BookingConflict() implements RoomMutationResult {}

  record UnknownAmenities() implements RoomMutationResult {}

  record TemporarilyUnavailable() implements RoomMutationResult {}
}
