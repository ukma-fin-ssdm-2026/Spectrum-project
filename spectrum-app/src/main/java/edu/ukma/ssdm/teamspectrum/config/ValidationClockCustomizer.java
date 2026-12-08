/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.config;

import io.quarkus.hibernate.validator.ValidatorFactoryCustomizer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.Clock;
import org.hibernate.validator.BaseHibernateValidatorConfiguration;

/** Keeps temporal bean validation on the same clock as availability and booking decisions. */
@ApplicationScoped
public class ValidationClockCustomizer implements ValidatorFactoryCustomizer {
  private final Clock clock;

  @Inject
  public ValidationClockCustomizer(Clock clock) {
    this.clock = clock;
  }

  @Override
  public void customize(BaseHibernateValidatorConfiguration<?> configuration) {
    configuration.clockProvider(() -> clock);
  }
}
