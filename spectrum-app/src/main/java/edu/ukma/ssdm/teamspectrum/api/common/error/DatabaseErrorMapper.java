/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.common.error;

import edu.ukma.ssdm.teamspectrum.logic.common.db.DatabaseTimeoutPredicate;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import org.jboss.logging.Logger;
import org.jooq.exception.DataAccessException;

/**
 * Database errors that reach the API after the retries. A timeout is temporary: the client gets
 * 503 with Retry-After and a message it can show (fail fast, the client retries later). Any other
 * database error is a fault on our side and stays 500, without details of the query.
 */
@Provider
public class DatabaseErrorMapper implements ExceptionMapper<DataAccessException> {
  static final String retryAfterSeconds = "5";
  static final String timeoutMessage =
      "The database did not respond in time. Please try again later.";
  private static final Logger logger = Logger.getLogger(DatabaseErrorMapper.class);
  private final DatabaseTimeoutPredicate isTimeout = new DatabaseTimeoutPredicate();

  @Override
  public Response toResponse(DataAccessException e) {
    if (isTimeout.test(e)) {
      logger.warn("Database timeout", e);
      return Response.status(Response.Status.SERVICE_UNAVAILABLE)
          .header("Retry-After", retryAfterSeconds)
          .type(MediaType.APPLICATION_JSON)
          .entity(new ErrorMessage(timeoutMessage))
          .build();
    }
    logger.error("Database error", e);
    return Response.serverError().build();
  }
}
