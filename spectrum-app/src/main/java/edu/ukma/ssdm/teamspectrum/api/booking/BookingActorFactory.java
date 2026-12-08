/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.booking;

import edu.ukma.ssdm.teamspectrum.api.common.parse.FieldIssue;
import edu.ukma.ssdm.teamspectrum.api.common.parse.ParseResult;
import edu.ukma.ssdm.teamspectrum.logic.auth.Role;
import edu.ukma.ssdm.teamspectrum.logic.booking.BookingActor;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@ApplicationScoped
public class BookingActorFactory {
  public ParseResult<BookingActor> create(String subject, Set<String> groups) {
    try {
      if (subject != null)
        return new ParseResult.Valid<>(
            new BookingActor(
                UUID.fromString(subject), groups != null && groups.contains(Role.Values.WORKER)));
    } catch (IllegalArgumentException invalid) {
      // Invalid credentials are translated to 401 by the controller.
    }
    return new ParseResult.Invalid<>(List.of(new FieldIssue("subject", "Invalid token subject")));
  }
}
