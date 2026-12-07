/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.currency;

public class ExchangeRateException extends RuntimeException {
  public ExchangeRateException(String message) {
    super(message);
  }

  public ExchangeRateException(String message, Throwable cause) {
    super(message, cause);
  }
}
