/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import edu.ukma.ssdm.teamspectrum.config.AppConfig.BookingConfig;
import edu.ukma.ssdm.teamspectrum.logic.common.PositiveDuration;
import java.time.Duration;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class BookingExpirationSchedulerTest {
  @Test
  void delegatesEachEnabledTriggerWithTheConfiguredBatchSize() {
    var repository = mock(BookingService.class);
    when(repository.expireDueBookings(7)).thenReturn(new BookingExpirationResult.Success(3));
    var scheduler = new BookingExpirationScheduler(repository, config(true));
    scheduler.startup(null);
    scheduler.scheduled();
    verify(repository, times(2)).expireDueBookings(7);
  }

  @Test
  void disablesBothStartupAndPeriodicSweeps() {
    var repository = mock(BookingService.class);
    var scheduler = new BookingExpirationScheduler(repository, config(false));
    scheduler.startup(null);
    scheduler.scheduled();
    verifyNoInteractions(repository);
  }

  @Test
  void returnsCompletedWorkOnTemporaryUnavailabilityAndRetriesNextTrigger() {
    var repository = mock(BookingService.class);
    when(repository.expireDueBookings(7))
        .thenReturn(new BookingExpirationResult.TemporarilyUnavailable(2))
        .thenReturn(new BookingExpirationResult.Success(4));
    var scheduler = new BookingExpirationScheduler(repository, config(true));
    assertEquals(2, scheduler.expireDueBookings());
    assertEquals(4, scheduler.expireDueBookings());
  }

  @Test
  void aFailedTriggerDoesNotPreventTheNextSweep() {
    var repository = mock(BookingService.class);
    when(repository.expireDueBookings(7))
        .thenThrow(new IllegalStateException("unexpected"))
        .thenReturn(new BookingExpirationResult.Success(1));
    var scheduler = new BookingExpirationScheduler(repository, config(true));
    scheduler.scheduled();
    scheduler.scheduled();
    verify(repository, times(2)).expireDueBookings(7);
  }

  private static BookingConfig config(boolean enabled) {
    return new BookingConfig(
        new PositiveDuration(Duration.ofSeconds(1)),
        new PositiveDuration(Duration.ofSeconds(10)),
        7,
        enabled);
  }
}
