/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.common.parse;

import java.util.List;

public sealed interface ParseResult<T> {
  record Valid<T>(T value) implements ParseResult<T> {}

  record Invalid<T>(List<FieldIssue> issues) implements ParseResult<T> {
    public Invalid {
      issues = List.copyOf(issues);
    }
  }
}
