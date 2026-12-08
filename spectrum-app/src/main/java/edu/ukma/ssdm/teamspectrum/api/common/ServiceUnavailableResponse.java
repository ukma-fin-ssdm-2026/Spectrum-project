/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.common;

import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

public final class ServiceUnavailableResponse {
  private ServiceUnavailableResponse() {}

  public static Response retryLater() {
    return Response.status(Response.Status.SERVICE_UNAVAILABLE)
        .header(HttpHeaders.RETRY_AFTER, "1")
        .build();
  }
}
