package app.newsman.bridge.quarkus;

import io.quarkus.runtime.configuration.DurationConverter;
import io.smallrye.config.SmallRyeConfigBuilder;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/** Makes the settings of the bridge from pairs, the way Quarkus reads them. */
final class Settings {
  private Settings() {}

  static NewsmanConfig of(String... pairs) {
    Map<String, String> values = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2) {
      values.put("quarkus.newsman." + pairs[i], pairs[i + 1]);
    }
    return new SmallRyeConfigBuilder()
        .withConverter(Duration.class, 200, new DurationConverter())
        .withMapping(NewsmanConfig.class)
        .withDefaultValues(values)
        .build()
        .getConfigMapping(NewsmanConfig.class);
  }
}
