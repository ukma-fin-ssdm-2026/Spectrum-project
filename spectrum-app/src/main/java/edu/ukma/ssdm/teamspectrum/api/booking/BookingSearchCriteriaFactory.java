/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.booking;

import edu.ukma.ssdm.teamspectrum.api.common.page.PaginationParams;
import edu.ukma.ssdm.teamspectrum.api.common.parse.FieldIssue;
import edu.ukma.ssdm.teamspectrum.api.common.parse.ParseResult;
import edu.ukma.ssdm.teamspectrum.logic.booking.BookingSearchCriteria;
import edu.ukma.ssdm.teamspectrum.logic.booking.BookingStatus;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.ArrayList;
import java.util.UUID;

@ApplicationScoped
public class BookingSearchCriteriaFactory {
  public ParseResult<BookingPageQuery> create(
      UUID hotelId, BookingStatus status, PaginationParams pagination) {
    var issues = new ArrayList<FieldIssue>();
    if (pagination.page() < 0)
      issues.add(new FieldIssue("page", "must be greater than or equal to 0"));
    if (pagination.limit() < 1 || pagination.limit() > 100)
      issues.add(new FieldIssue("limit", "must be between 1 and 100"));
    long offset = (long) pagination.page() * pagination.limit();
    if (offset > Integer.MAX_VALUE)
      issues.add(new FieldIssue("page", "Pagination offset is too large"));
    if (!issues.isEmpty()) return new ParseResult.Invalid<>(issues);
    return new ParseResult.Valid<>(
        new BookingPageQuery(
            new BookingSearchCriteria(hotelId, null, status), (int) offset, pagination.limit()));
  }
}
