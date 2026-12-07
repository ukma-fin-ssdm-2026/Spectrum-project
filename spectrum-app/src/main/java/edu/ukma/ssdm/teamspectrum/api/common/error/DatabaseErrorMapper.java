/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.common.error;

import edu.ukma.ssdm.teamspectrum.logic.common.db.DatabaseTimeoutPredicate;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import java.sql.SQLException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import org.jboss.logging.Logger;
import org.jooq.exception.DataAccessException;

/**
 * Database errors that reach the API after the retries. A timeout or a lost connection is
 * temporary: the client gets 503 with Retry-After and a message it can show (fail fast, the client
 * retries later). Any other database error is a fault on our side and stays 500, without details
 * of the query.
 */
@Provider
public class DatabaseErrorMapper implements ExceptionMapper<DataAccessException> {
  static final String retryAfterSeconds = "5";
  static final String timeoutMessage =
      "The database did not respond in time. Please try again later.";
  static final String unavailableMessage = "The database is unavailable. Please try again later.";

  /** SQLState class 08: connection exception (refused, broken, cannot be established). */
  private static final String connectionErrorClass = "08";

  private static final Logger logger = Logger.getLogger(DatabaseErrorMapper.class);
  private final DatabaseTimeoutPredicate isTimeout = new DatabaseTimeoutPredicate();

  @Override
  public Response toResponse(DataAccessException e) {
    if (isTimeout.test(e)) {
      logger.warn("Database timeout", e);
      return unavailable(timeoutMessage);
    }
    if (isConnectionError(e)) {
      logger.warn("Database unavailable", e);
      return unavailable(unavailableMessage);
    }
    logger.error("Database error", e);
    return Response.serverError().build();
  }

  private static Response unavailable(String message) {
    return Response.status(Response.Status.SERVICE_UNAVAILABLE)
        .header("Retry-After", retryAfterSeconds)
        .type(MediaType.APPLICATION_JSON)
        .entity(new ErrorMessage(message))
        .build();
  }

  private static boolean isConnectionError(Throwable failure) {
    Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    for (Throwable cause = failure; cause != null && visited.add(cause); cause = cause.getCause()) {
      if (cause instanceof SQLException sql
          && sql.getSQLState() != null
          && sql.getSQLState().startsWith(connectionErrorClass)) {
        return true;
      }
    }
    return false;
  }
}
