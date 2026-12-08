/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.currency;

public sealed interface CacheFetchResult<T> {
  record FetchResultSuccess<T>(T value) implements CacheFetchResult<T> {}

  record Miss<T>() implements CacheFetchResult<T> {}
}
