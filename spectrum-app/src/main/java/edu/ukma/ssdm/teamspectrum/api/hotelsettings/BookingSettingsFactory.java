/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.hotelsettings;

import edu.ukma.ssdm.teamspectrum.api.common.parse.FieldIssue;
import edu.ukma.ssdm.teamspectrum.api.common.parse.ParseResult;
import edu.ukma.ssdm.teamspectrum.logic.hotelsettings.HotelBookingSettings;
import jakarta.enterprise.context.ApplicationScoped;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

@ApplicationScoped
public class BookingSettingsFactory {
  public ParseResult<HotelBookingSettings> create(BookingSettings request) {
    if (request == null)
      return new ParseResult.Invalid<>(List.of(new FieldIssue("request", "must not be null")));
    var issues = new ArrayList<FieldIssue>();
    Duration expiration = null;
    LocalTime checkIn = null;
    try {
      if (request.pendingBookingExpiration() != null)
        expiration = Duration.parse(request.pendingBookingExpiration());
    } catch (DateTimeException | ArithmeticException invalid) {
      /* Report a field issue below. */
    }
    if (expiration == null
        || expiration.isZero()
        || expiration.isNegative()
        || expiration.getNano() != 0)
      issues.add(
          new FieldIssue(
              "pendingBookingExpiration", "must be a positive ISO-8601 duration in whole seconds"));
    try {
      if (request.checkInTime() != null) checkIn = LocalTime.parse(request.checkInTime());
    } catch (DateTimeException invalid) {
      /* Report a field issue below. */
    }
    if (checkIn == null || checkIn.getNano() != 0)
      issues.add(new FieldIssue("checkInTime", "must be a valid local time in whole seconds"));
    try {
      if (request.timeZone() == null)
        issues.add(new FieldIssue("timeZone", "must be a valid zone ID"));
      else ZoneId.of(request.timeZone());
    } catch (DateTimeException invalid) {
      issues.add(new FieldIssue("timeZone", "must be a valid zone ID"));
    }
    if (!issues.isEmpty()) return new ParseResult.Invalid<>(issues);
    return new ParseResult.Valid<>(
        new HotelBookingSettings(expiration.getSeconds(), checkIn, request.timeZone()));
  }

  public BookingSettings toApi(HotelBookingSettings settings) {
    return new BookingSettings(
        Duration.ofSeconds(settings.pendingBookingExpirationSeconds()).toString(),
        settings.checkInTime().toString(),
        settings.timeZone());
  }
}
