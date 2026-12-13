package app.newsman.bridge.micronaut;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.NewsmanClient;
import io.micronaut.context.ApplicationContext;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class NewsmanConfigurationTest {
  @Test
  void theDefaultsAreThoseOfTheSdk() {
    try (ApplicationContext context = Support.context()) {
      NewsmanConfiguration configuration = context.getBean(NewsmanConfiguration.class);

      assertNull(configuration.getApiKey());
      assertFalse(configuration.hasApiKey());
      assertNull(configuration.getUserId());
      assertNull(configuration.getListId());
      assertEquals("https://api.newsman.app/v2/", configuration.getEndpoint());
      assertEquals(Duration.ofSeconds(30), configuration.getTimeout());
      assertEquals(2, configuration.getMaxRetries());
      assertEquals(Duration.ofMillis(500), configuration.getRetryDelay());
      assertFalse(configuration.isWaitOnRateLimit());
      assertEquals("newsman-bridge-micronaut/1.0.0", configuration.getUserAgentSuffix());
      assertFalse(configuration.getMail().isEnabled());
      assertNull(configuration.getMail().getSmtpAccountId());
      assertFalse(configuration.getWebhook().isEnabled());
      assertEquals("/newsman/webhook", configuration.getWebhook().getPath());
      assertNull(configuration.getWebhook().getSecret());
      assertEquals(5_000_000, configuration.getWebhook().getMaxBytes());
      assertNull(configuration.getTracking().getRemarketingId());
      assertTrue(configuration.getHealth().isEnabled());
      assertEquals(Duration.ofSeconds(60), configuration.getHealth().getCache());
    }
  }

  @Test
  void everySettingIsReadFromTheConfiguration() {
    try (ApplicationContext context =
        Support.context(
            "newsman.api-key", "abcdef",
            "newsman.user-id", "7",
            "newsman.list-id", "12345",
            "newsman.endpoint", "https://api.example.org/v2/",
            "newsman.timeout", "5s",
            "newsman.max-retries", "4",
            "newsman.retry-delay", "250ms",
            "newsman.wait-on-rate-limit", "true",
            "newsman.user-agent-suffix", "my-shop/2.1",
            "newsman.mail.enabled", "true",
            "newsman.mail.smtp-account-id", "acc-9",
            "newsman.webhook.enabled", "true",
            "newsman.webhook.path", "/hooks/newsman",
            "newsman.webhook.secret", "s3cret-of-the-hook",
            "newsman.webhook.max-bytes", "1000",
            "newsman.tracking.remarketing-id", "11-22-33-abcdef",
            "newsman.tracking.site-id", "11",
            "newsman.tracking.list-id", "22",
            "newsman.tracking.form-id", "33",
            "newsman.tracking.control-list-hash", "abcdef",
            "newsman.tracking.script-host", "https://t.example.org",
            "newsman.tracking.currency", "EUR",
            "newsman.health.enabled", "false",
            "newsman.health.cache", "10s")) {
      NewsmanConfiguration configuration = context.getBean(NewsmanConfiguration.class);

      assertEquals("abcdef", configuration.getApiKey());
      assertTrue(configuration.hasApiKey());
      assertEquals("7", configuration.getUserId());
      assertEquals(12345L, configuration.getListId());
      assertEquals("https://api.example.org/v2/", configuration.getEndpoint());
      assertEquals(Duration.ofSeconds(5), configuration.getTimeout());
      assertEquals(4, configuration.getMaxRetries());
      assertEquals(Duration.ofMillis(250), configuration.getRetryDelay());
      assertTrue(configuration.isWaitOnRateLimit());
      assertEquals("my-shop/2.1", configuration.getUserAgentSuffix());
      assertTrue(configuration.getMail().isEnabled());
      assertEquals("acc-9", configuration.getMail().getSmtpAccountId());
      assertTrue(configuration.getWebhook().isEnabled());
      assertEquals("/hooks/newsman", configuration.getWebhook().getPath());
      assertEquals("s3cret-of-the-hook", configuration.getWebhook().getSecret());
      assertEquals(1000, configuration.getWebhook().getMaxBytes());
      assertEquals("11-22-33-abcdef", configuration.getTracking().getRemarketingId());
      assertEquals("11", configuration.getTracking().getSiteId());
      assertEquals("22", configuration.getTracking().getListId());
      assertEquals("33", configuration.getTracking().getFormId());
      assertEquals("abcdef", configuration.getTracking().getControlListHash());
      assertEquals("https://t.example.org", configuration.getTracking().getScriptHost());
      assertEquals("EUR", configuration.getTracking().getCurrency());
      assertFalse(configuration.getHealth().isEnabled());
      assertEquals(Duration.ofSeconds(10), configuration.getHealth().getCache());
    }
  }

  @Test
  void theKeyAndTheSecretAreNeverInTheText() {
    try (ApplicationContext context =
        Support.context(
            "newsman.api-key", "1-verysecretkey",
            "newsman.webhook.secret", "s3cret-of-the-hook",
            "newsman.list-id", "12345")) {
      String text = context.getBean(NewsmanConfiguration.class).toString();

      assertFalse(text.contains("verysecretkey"), text);
      assertFalse(text.contains("s3cret-of-the-hook"), text);
      assertTrue(text.contains("apiKey: ***"), text);
      assertTrue(text.contains("secret: ***"), text);
      assertTrue(text.contains("listId: 12345"), text);
    }
  }

  @Test
  void theUserIdAndTheKeyGivenApartMakeTheToken() {
    NewsmanConfiguration configuration = new NewsmanConfiguration();
    configuration.setUserId(" 7 ");
    configuration.setApiKey(" abcdef ");

    NewsmanClient client = configuration.clientBuilder().build();

    assertEquals("7", client.userId());
  }

  @Test
  void aKeyThatCarriesTheUserIdIsTakenAsItIs() {
    NewsmanConfiguration configuration = new NewsmanConfiguration();
    configuration.setUserId("7");
    configuration.setApiKey("9-abcdef");

    assertEquals("9", configuration.clientBuilder().build().userId());
  }

  @Test
  void theClientBuilderCarriesTheSettings() {
    NewsmanConfiguration configuration = new NewsmanConfiguration();
    configuration.setApiKey(Support.KEY);
    configuration.setEndpoint("https://api.example.org/v2/");
    configuration.setTimeout(Duration.ofSeconds(7));
    configuration.setUserAgentSuffix("my-shop/2.1");

    NewsmanClient client = configuration.clientBuilder().build();

    assertEquals("https://api.example.org/v2/", client.endpoint());
    assertEquals(Duration.ofSeconds(7), client.timeout());
    assertTrue(client.userAgent().endsWith("my-shop/2.1"), client.userAgent());
  }

  @Test
  void aClientWithoutAKeyIsRefusedWithoutNamingAKey() {
    NewsmanConfiguration configuration = new NewsmanConfiguration();
    configuration.setApiKey("  ");

    InvalidArgumentException failure =
        assertThrows(InvalidArgumentException.class, configuration::clientBuilder);

    assertTrue(failure.getMessage().contains("newsman.api-key"), failure.getMessage());
  }

  @Test
  void aKeyOfTheWrongShapeIsRefusedWithoutShowingIt() {
    NewsmanConfiguration configuration = new NewsmanConfiguration();
    configuration.setApiKey("notatoken");

    InvalidArgumentException failure =
        assertThrows(InvalidArgumentException.class, configuration::clientBuilder);

    assertFalse(failure.getMessage().contains("notatoken"), failure.getMessage());
  }

  @Test
  void theConfigurationMetadataDescribesEverySetting() throws IOException {
    String metadata;
    try (InputStream in =
        getClass().getResourceAsStream("/META-INF/spring-configuration-metadata.json")) {
      metadata = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }

    for (String name :
        new String[] {
          "newsman.api-key", "newsman.user-id", "newsman.list-id", "newsman.endpoint",
          "newsman.timeout", "newsman.max-retries", "newsman.retry-delay",
          "newsman.wait-on-rate-limit", "newsman.user-agent-suffix", "newsman.mail.enabled",
          "newsman.mail.smtp-account-id", "newsman.webhook.enabled", "newsman.webhook.path",
          "newsman.webhook.secret", "newsman.webhook.max-bytes",
          "newsman.tracking.remarketing-id", "newsman.tracking.site-id",
          "newsman.tracking.list-id", "newsman.tracking.form-id",
          "newsman.tracking.control-list-hash", "newsman.tracking.script-host",
          "newsman.tracking.currency", "newsman.health.enabled", "newsman.health.cache"
        }) {
      int at = metadata.indexOf("\"name\":\"" + name + "\"");
      assertTrue(at >= 0, name);
      int end = metadata.indexOf('}', at);
      assertTrue(metadata.substring(at, end).contains("\"description\":\""), name);
    }
  }
}
