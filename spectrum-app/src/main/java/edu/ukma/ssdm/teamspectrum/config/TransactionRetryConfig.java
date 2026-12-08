/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.config;

import edu.ukma.ssdm.teamspectrum.config.AppConfig.RetryConfig;
import edu.ukma.ssdm.teamspectrum.logic.common.PositiveDuration;

public interface TransactionRetryConfig {
  PositiveDuration lockTimeout();

  PositiveDuration retryBudget();

  boolean expirationEnabled();

  RetryConfig retry();
}
