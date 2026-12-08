/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.booking;

import edu.ukma.ssdm.teamspectrum.api.common.page.PageResponse;
import edu.ukma.ssdm.teamspectrum.api.common.page.PaginationParams;
import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(name = "BookingPageResponse", description = "A page of bookings")
public class BookingPageResponse extends PageResponse<Booking> {
  public BookingPageResponse(List<Booking> items, long totalItems, PaginationParams params) {
    super(items, totalItems, params);
  }
}
