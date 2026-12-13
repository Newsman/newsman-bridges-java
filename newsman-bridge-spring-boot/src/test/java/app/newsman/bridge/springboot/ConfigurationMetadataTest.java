package app.newsman.bridge.springboot;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The file IDEs read to complete and describe the settings. */
class ConfigurationMetadataTest {
  private static final List<String> SETTINGS =
      List.of(
          "newsman.api-key",
          "newsman.user-id",
          "newsman.list-id",
          "newsman.endpoint",
          "newsman.timeout",
          "newsman.max-retries",
          "newsman.retry-delay",
          "newsman.wait-on-rate-limit",
          "newsman.user-agent-suffix",
          "newsman.mail.enabled",
          "newsman.mail.smtp-account-id",
          "newsman.webhook.enabled",
          "newsman.webhook.path",
          "newsman.webhook.secret",
          "newsman.webhook.max-bytes",
          "newsman.tracking.remarketing-id",
          "newsman.tracking.site-id",
          "newsman.tracking.list-id",
          "newsman.tracking.form-id",
          "newsman.tracking.control-list-hash",
          "newsman.tracking.script-host",
          "newsman.tracking.currency",
          "newsman.rate-limiter.redis.enabled",
          "newsman.rate-limiter.redis.share",
          "newsman.rate-limiter.redis.max-wait",
          "newsman.rate-limiter.redis.key-prefix",
          "newsman.health.cache",
          "management.health.newsman.enabled");

  @Test
  void theMetadataFileHoldsEverySettingWithItsDescription() throws Exception {
    String json = read("META-INF/spring-configuration-metadata.json");

    for (String setting : SETTINGS) {
      int at = json.indexOf("\"name\": \"" + setting + "\"");
      assertThat(at).as(setting).isPositive();
      int end = json.indexOf('}', at);
      assertThat(json.substring(at, end)).as(setting).contains("\"description\": \"");
    }
    long described = json.lines().filter(line -> line.contains("\"description\"")).count();
    assertThat(described).as("a setting this test does not know").isEqualTo(SETTINGS.size());
  }

  @Test
  void theMetadataFileHoldsTheDefaults() throws Exception {
    String json =
        read("META-INF/spring-configuration-metadata.json")
            .replaceAll("\\s+", " ")
            .replace("\\/", "/");
    assertThat(json).doesNotContain("&lt;").doesNotContain("{@");

    assertThat(json).contains("\"defaultValue\": \"https://api.newsman.app/v2/\"");
    assertThat(json).contains("\"defaultValue\": \"30s\"");
    assertThat(json).contains("\"defaultValue\": \"500ms\"");
    assertThat(json).contains("\"defaultValue\": \"/newsman/webhook\"");
    assertThat(json).contains("\"defaultValue\": 5000000");
    assertThat(json).contains("\"defaultValue\": \"" + BridgeVersion.USER_AGENT + "\"");
    assertThat(json).contains("\"defaultValue\": \"newsman:rate:\"");
  }

  @Test
  void theAutoConfigurationsAreListedForSpringBoot() throws Exception {
    String imports =
        read("META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports");

    assertThat(imports.lines())
        .containsExactly(
            NewsmanAutoConfiguration.class.getName(),
            NewsmanServicesAutoConfiguration.class.getName(),
            NewsmanMailAutoConfiguration.class.getName(),
            NewsmanWebhookAutoConfiguration.class.getName(),
            NewsmanHealthAutoConfiguration.class.getName());
  }

  private static String read(String resource) throws Exception {
    try (InputStream in =
        ConfigurationMetadataTest.class.getClassLoader().getResourceAsStream(resource)) {
      assertThat(in).as(resource).isNotNull();
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }
}
