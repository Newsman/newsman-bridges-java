package app.newsman.bridge.springboot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.testing.MockApi;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class NewsmanPropertiesTest {
  @Test
  void theDefaultsAreThoseOfTheSdk() {
    NewsmanProperties properties = new NewsmanProperties();

    assertThat(properties.getEndpoint()).isEqualTo(NewsmanClient.DEFAULT_ENDPOINT);
    assertThat(properties.getTimeout()).isEqualTo(NewsmanClient.DEFAULT_TIMEOUT);
    assertThat(properties.getMaxRetries()).isEqualTo(NewsmanClient.DEFAULT_MAX_RETRIES);
    assertThat(properties.getRetryDelay()).isEqualTo(NewsmanClient.DEFAULT_RETRY_DELAY);
    assertThat(properties.isWaitOnRateLimit()).isFalse();
    assertThat(properties.getMail().isEnabled()).isFalse();
    assertThat(properties.getWebhook().isEnabled()).isFalse();
    assertThat(properties.getWebhook().getPath()).isEqualTo("/newsman/webhook");
    assertThat(properties.getWebhook().getMaxBytes()).isEqualTo(5_000_000);
    assertThat(properties.getRateLimiter().getRedis().isEnabled()).isFalse();
    assertThat(properties.getRateLimiter().getRedis().getKeyPrefix()).isEqualTo("newsman:rate:");
    assertThat(properties.getHealth().getCache()).isEqualTo(Duration.ofMinutes(1));
    assertThat(properties.hasApiKey()).isFalse();
  }

  @Test
  void theKeyAndTheWebhookSecretAreNeverInToString() {
    NewsmanProperties properties = new NewsmanProperties();
    properties.setApiKey("1-0123456789abcdef");
    properties.setUserId("1");
    properties.getWebhook().setSecret("a-long-random-text");

    String text = properties.toString();

    assertThat(text).doesNotContain("0123456789abcdef").doesNotContain("a-long-random-text");
    assertThat(text).contains("apiKey: ***").contains("secret: ***").contains("userId: 1");
    assertThat(properties.getWebhook().toString()).doesNotContain("a-long-random-text");
    assertThat(new NewsmanProperties().toString()).contains("apiKey: (not set)");
  }

  @Test
  void theClientIsBuiltFromTheTokenOrFromTheUserIdAndTheKey() {
    MockApi api = new MockApi().reply(List.of()).reply(List.of()).reply(List.of());

    NewsmanProperties token = new NewsmanProperties();
    token.setApiKey(" 7-abc123 ");
    assertThat(token.clientBuilder().transport(api).build().userId()).isEqualTo("7");

    NewsmanProperties apart = new NewsmanProperties();
    apart.setUserId("8");
    apart.setApiKey("abc123");
    NewsmanClient client = apart.clientBuilder().transport(api).build();
    client.list().all();
    assertThat(client.userId()).isEqualTo("8");
    assertThat(api.lastRequest().header("Authorization")).contains("8-abc123");

    NewsmanProperties both = new NewsmanProperties();
    both.setUserId("8");
    both.setApiKey("8-abc123");
    assertThat(both.clientBuilder().transport(api).build().userId()).isEqualTo("8");
  }

  @Test
  void theSettingsReachTheClient() {
    MockApi api = new MockApi().reply(List.of());
    NewsmanProperties properties = new NewsmanProperties();
    properties.setApiKey("1-abc");
    properties.setEndpoint("https://api.example.org/v2");
    properties.setTimeout(Duration.ofSeconds(7));
    properties.setUserAgentSuffix("my-shop/2.1");

    NewsmanClient client = properties.clientBuilder().transport(api).build();
    client.list().all();

    assertThat(client.endpoint()).isEqualTo("https://api.example.org/v2/");
    assertThat(client.timeout()).isEqualTo(Duration.ofSeconds(7));
    assertThat(api.lastRequest().url()).startsWith("https://api.example.org/v2/");
    assertThat(api.lastRequest().timeout()).isEqualTo(Duration.ofSeconds(7));
    assertThat(api.lastRequest().header("User-Agent")).endsWith(" my-shop/2.1");
  }

  @Test
  void aMissingOrWrongKeyIsRefusedWithoutTheKeyInTheMessage() {
    assertThatThrownBy(() -> new NewsmanProperties().clientBuilder())
        .isInstanceOf(InvalidArgumentException.class)
        .hasMessageContaining("newsman.api-key");

    NewsmanProperties wrong = new NewsmanProperties();
    wrong.setApiKey("not a key 0123456789abcdef");
    assertThatThrownBy(wrong::clientBuilder)
        .isInstanceOf(InvalidArgumentException.class)
        .satisfies(e -> assertThat(e.getMessage()).doesNotContain("0123456789abcdef"));
  }
}
