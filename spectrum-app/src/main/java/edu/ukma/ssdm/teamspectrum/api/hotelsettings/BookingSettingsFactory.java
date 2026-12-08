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
    LocalTime checkIn = parseTime(request.checkInTime(), "checkInTime", issues);
    LocalTime checkOut = parseTime(request.checkOutTime(), "checkOutTime", issues);
    if (checkIn != null && checkOut != null && checkOut.isAfter(checkIn))
      issues.add(new FieldIssue("checkOutTime", "must be at or before check-in time"));
    try {
      if (request.timeZone() == null)
        issues.add(new FieldIssue("timeZone", "must be a valid zone ID"));
      else ZoneId.of(request.timeZone());
    } catch (DateTimeException invalid) {
      issues.add(new FieldIssue("timeZone", "must be a valid zone ID"));
    }
    if (!issues.isEmpty()) return new ParseResult.Invalid<>(issues);
    return new ParseResult.Valid<>(
        new HotelBookingSettings(expiration.getSeconds(), checkIn, checkOut, request.timeZone()));
  }

  private static LocalTime parseTime(String value, String field, List<FieldIssue> issues) {
    try {
      if (value != null) {
        var time = LocalTime.parse(value);
        if (time.getNano() == 0) return time;
      }
    } catch (DateTimeException invalid) {
      /* Report a field issue below. */
    }
    issues.add(new FieldIssue(field, "must be a valid local time in whole seconds"));
    return null;
  }

  public BookingSettings toApi(HotelBookingSettings settings) {
    return new BookingSettings(
        Duration.ofSeconds(settings.pendingBookingExpirationSeconds()).toString(),
        settings.checkInTime().toString(),
        settings.checkOutTime().toString(),
        settings.timeZone());
  }
}
