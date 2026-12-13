package app.newsman.bridge.quarkus;

import java.util.Optional;

/** Small helpers for the text of the settings. */
final class Texts {
  private Texts() {}

  /** The trimmed text of a setting; empty when it is not set. */
  static String of(Optional<String> value) {
    return value == null ? "" : of(value.orElse(""));
  }

  /** The trimmed text; empty for null. */
  static String of(String value) {
    return value == null ? "" : value.trim();
  }
}
