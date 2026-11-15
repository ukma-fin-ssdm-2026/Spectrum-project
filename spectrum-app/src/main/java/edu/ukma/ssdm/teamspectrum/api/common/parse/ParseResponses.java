/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.common.parse;

import edu.ukma.ssdm.teamspectrum.api.common.error.ValidationError;
import jakarta.ws.rs.core.Response;
import java.util.List;

public final class ParseResponses {
  private ParseResponses() {}

  public static Response badRequest(List<FieldIssue> issues) {
    return Response.status(Response.Status.BAD_REQUEST)
        .entity(
            new ValidationError(
                issues.stream()
                    .map(issue -> new ValidationError.FieldError(issue.path(), issue.message()))
                    .toList()))
        .build();
  }
}
