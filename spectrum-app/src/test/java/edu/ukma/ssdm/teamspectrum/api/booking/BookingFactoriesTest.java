/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.booking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import edu.ukma.ssdm.teamspectrum.api.common.page.PaginationParams;
import edu.ukma.ssdm.teamspectrum.api.common.parse.FieldIssue;
import edu.ukma.ssdm.teamspectrum.api.common.parse.ParseResult;
import edu.ukma.ssdm.teamspectrum.logic.booking.BookingActor;
import edu.ukma.ssdm.teamspectrum.logic.booking.BookingSearchCriteria;
import edu.ukma.ssdm.teamspectrum.logic.booking.CancelBookingCommand;
import edu.ukma.ssdm.teamspectrum.logic.booking.CreateBookingCommand;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

@Tag("unit")
class BookingFactoriesTest {
  private final BookingCommandFactory commands = new BookingCommandFactory();
  private final LocalDate checkIn = LocalDate.of(2030, 5, 1);
  private final UUID hotel = UUID.randomUUID();
  private final UUID room = UUID.randomUUID();

  @Test
  void createRetainsHotelRoomAndDates() {
    assertEquals(
        new ParseResult.Valid<>(
            new CreateBookingCommand(hotel, room, checkIn, checkIn.plusDays(1))),
        commands.create(new CreateBooking(hotel, room, checkIn, checkIn.plusDays(1))));
  }

  @Test
  void missingCreateFieldsAreReportedTogether() {
    var result =
        assertInstanceOf(
            ParseResult.Invalid.class, commands.create(new CreateBooking(null, null, null, null)));
    assertEquals(4, result.issues().size());
    assertEquals(new FieldIssue("hotelId", "must not be null"), result.issues().getFirst());
    assertInstanceOf(ParseResult.Invalid.class, commands.create(null));
  }

  @Test
  void checkoutMustFollowCheckin() {
    for (var checkout : java.util.List.of(checkIn, checkIn.minusDays(1))) {
      var result =
          assertInstanceOf(
              ParseResult.Invalid.class,
              commands.create(new CreateBooking(hotel, room, checkIn, checkout)));
      assertEquals("checkOut", ((FieldIssue) result.issues().getFirst()).path());
    }
  }

  @Test
  void cancellationAcceptsEmptyAndBoundaryReasons() {
    assertEquals(new ParseResult.Valid<>(new CancelBookingCommand(null)), commands.cancel(null));
    assertEquals(
        new ParseResult.Valid<>(new CancelBookingCommand(null)),
        commands.cancel(new CancelBooking(null)));
    for (String reason : java.util.List.of("", "x".repeat(1000))) {
      assertEquals(
          new ParseResult.Valid<>(new CancelBookingCommand(reason)),
          commands.cancel(new CancelBooking(reason)));
    }
    assertInstanceOf(
        ParseResult.Invalid.class, commands.cancel(new CancelBooking("x".repeat(1001))));
  }

  @Test
  void pageBoundsAndOverflowAreValidated() {
    var factory = new BookingSearchCriteriaFactory();
    assertEquals(
        new ParseResult.Valid<>(
            new BookingPageQuery(new BookingSearchCriteria(null, null, null), 20, 10)),
        factory.create(null, null, new PaginationParams(2, 10)));
    for (var pagination :
        java.util.List.of(
            new PaginationParams(-1, 10),
            new PaginationParams(0, 0),
            new PaginationParams(0, 101),
            new PaginationParams(Integer.MAX_VALUE, 100))) {
      assertInstanceOf(ParseResult.Invalid.class, factory.create(null, null, pagination));
    }
    assertInstanceOf(
        ParseResult.Valid.class,
        factory.create(null, null, new PaginationParams(Integer.MAX_VALUE, 1)));
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"invalid", "person@example.com"})
  void invalidJwtSubjectsAreRejected(String subject) {
    assertInstanceOf(
        ParseResult.Invalid.class, new BookingActorFactory().create(subject, Set.of("CLIENT")));
  }

  @Test
  void actorUsesUuidSubjectAndWorkerGroup() {
    var id = UUID.randomUUID();
    var factory = new BookingActorFactory();
    assertEquals(
        new ParseResult.Valid<>(new BookingActor(id, false)),
        factory.create(id.toString(), Set.of("CLIENT")));
    assertEquals(
        new ParseResult.Valid<>(new BookingActor(id, true)),
        factory.create(id.toString(), Set.of("WORKER")));
  }
}
