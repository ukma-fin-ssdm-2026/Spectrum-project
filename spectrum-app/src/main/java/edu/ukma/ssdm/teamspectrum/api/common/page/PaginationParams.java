/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.common.page;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.QueryParam;

public record PaginationParams(
    @QueryParam("page") @DefaultValue("0") @Min(0) @Max(maxPage) int page,
    @QueryParam("limit") @DefaultValue("10") @Min(1) @Max(maxLimit) int limit) {
  static final int maxLimit = 100;

  /** The offset is page × limit, so a larger page would not fit into an int. */
  static final int maxPage = Integer.MAX_VALUE / maxLimit;
}
