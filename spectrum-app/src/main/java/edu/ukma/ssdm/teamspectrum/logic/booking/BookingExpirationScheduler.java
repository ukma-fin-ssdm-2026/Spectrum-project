/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

import edu.ukma.ssdm.teamspectrum.config.AppConfig.BookingConfig;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

/** Bounded database-driven reconciliation. No local deadline state is shared between sweeps. */
@ApplicationScoped
public class BookingExpirationScheduler {
  private static final Logger LOG = Logger.getLogger(BookingExpirationScheduler.class);
  private final BookingService service;
  private final BookingConfig config;

  @Inject
  public BookingExpirationScheduler(BookingService service, BookingConfig config) {
    this.service = service;
    this.config = config;
  }

  void startup(@Observes StartupEvent event) {
    if (config.expirationEnabled()) sweepSafely();
  }

  @Scheduled(
      every = "${app.booking.expiration-interval:60s}",
      concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
  void scheduled() {
    if (config.expirationEnabled()) sweepSafely();
  }

  private void sweepSafely() {
    try {
      expireDueBookings();
    } catch (RuntimeException failure) {
      LOG.warn("Booking expiration sweep failed; the next sweep will retry", failure);
    }
  }

  public int expireDueBookings() {
    return switch (service.expireDueBookings(config.expirationBatchSize())) {
      case BookingExpirationResult.Success result -> result.expired();
      case BookingExpirationResult.TemporarilyUnavailable result -> {
        LOG.warn("Booking expiration temporarily unavailable; the next sweep will retry");
        yield result.expired();
      }
    };
  }
}
