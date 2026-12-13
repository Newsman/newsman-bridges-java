package app.newsman.bridge.quarkus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class NewsmanConfigTest {
  @Test
  void theDefaultsAreThoseOfTheSdk() {
    NewsmanConfig config = Settings.of();

    assertFalse(config.apiKey().isPresent());
    assertFalse(config.listId().isPresent());
    assertEquals("https://api.newsman.app/v2/", config.endpoint());
    assertEquals(Duration.ofSeconds(30), config.timeout());
    assertEquals(2, config.maxRetries());
    assertEquals(Duration.ofMillis(500), config.retryDelay());
    assertFalse(config.waitOnRateLimit());
    assertEquals("newsman-bridge-quarkus/1.0.0", config.userAgentSuffix());
    assertFalse(config.webhook().secret().isPresent());
    assertEquals(5_000_000L, config.webhook().maxBytes());
    assertEquals(Duration.ofSeconds(60), config.health().cache());
  }

  @Test
  void theSettingsAreRead() {
    NewsmanConfig config =
        Settings.of(
            "api-key", "1-abc", "list-id", "12345", "timeout", "5s", "retry-delay", "250ms",
            "mail.smtp-account-id", "acc1", "webhook.secret", "s3cret", "health.cache", "10");

    assertEquals("1-abc", config.apiKey().get());
    assertEquals(12345L, config.listId().getAsLong());
    assertEquals(Duration.ofSeconds(5), config.timeout());
    assertEquals(Duration.ofMillis(250), config.retryDelay());
    assertEquals("acc1", config.mail().smtpAccountId().get());
    assertEquals("s3cret", config.webhook().secret().get());
    assertEquals(Duration.ofSeconds(10), config.health().cache());
  }

  @Test
  void theTokenIsTheKeyOrTheUserIdAndTheKey() {
    assertEquals("", NewsmanProducers.token(Settings.of()));
    assertEquals("1-abc", NewsmanProducers.token(Settings.of("api-key", " 1-abc ")));
    assertEquals("7-abc", NewsmanProducers.token(Settings.of("api-key", "abc", "user-id", "7")));
    assertEquals(
        "1-abc", NewsmanProducers.token(Settings.of("api-key", "1-abc", "user-id", "7")));
    assertEquals("", NewsmanProducers.token(Settings.of("user-id", "7")));
    assertTrue(NewsmanProducers.token(Settings.of("api-key", "   ")).isEmpty());
  }
}
