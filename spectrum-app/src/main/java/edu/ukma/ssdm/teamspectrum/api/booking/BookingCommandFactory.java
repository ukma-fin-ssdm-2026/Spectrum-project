/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.booking;

import edu.ukma.ssdm.teamspectrum.api.common.parse.FieldIssue;
import edu.ukma.ssdm.teamspectrum.api.common.parse.ParseResult;
import edu.ukma.ssdm.teamspectrum.logic.booking.CancelBookingCommand;
import edu.ukma.ssdm.teamspectrum.logic.booking.CreateBookingCommand;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.ArrayList;
import java.util.List;

@ApplicationScoped
public class BookingCommandFactory {
  public ParseResult<CreateBookingCommand> create(CreateBooking request) {
    var issues = new ArrayList<FieldIssue>();
    if (request == null)
      return new ParseResult.Invalid<>(List.of(new FieldIssue("request", "must not be null")));
    if (request.hotelId() == null) issues.add(new FieldIssue("hotelId", "must not be null"));
    if (request.roomId() == null) issues.add(new FieldIssue("roomId", "must not be null"));
    if (request.checkIn() == null) issues.add(new FieldIssue("checkIn", "must not be null"));
    if (request.checkOut() == null) issues.add(new FieldIssue("checkOut", "must not be null"));
    if (request.checkIn() != null
        && request.checkOut() != null
        && !request.checkOut().isAfter(request.checkIn())) {
      issues.add(new FieldIssue("checkOut", "must be after checkIn"));
    }
    if (!issues.isEmpty()) return new ParseResult.Invalid<>(issues);
    return new ParseResult.Valid<>(
        new CreateBookingCommand(
            request.hotelId(), request.roomId(), request.checkIn(), request.checkOut()));
  }

  public ParseResult<CancelBookingCommand> cancel(CancelBooking request) {
    String reason = request == null ? null : request.reason();
    if (reason != null && reason.length() > 1000)
      return new ParseResult.Invalid<>(
          List.of(new FieldIssue("reason", "size must be between 0 and 1000")));
    return new ParseResult.Valid<>(new CancelBookingCommand(reason));
  }
}
