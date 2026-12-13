package app.newsman.bridge.micronaut;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import app.newsman.sdk.testing.MockApi;
import io.micronaut.context.ApplicationContext;
import io.micronaut.health.HealthStatus;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.exceptions.HttpClientResponseException;
import io.micronaut.management.health.indicator.HealthResult;
import io.micronaut.runtime.server.EmbeddedServer;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

class NewsmanHealthIndicatorTest {
  private static final List<Map<String, Object>> TWO_LISTS =
      List.of(Map.of("list_id", "1", "list_name", "Main"), Map.of("list_id", "2"));

  private static ApplicationContext application(MockApi api, Object... more) {
    Object[] settings = new Object[more.length + 2];
    settings[0] = "newsman.api-key";
    settings[1] = "1-verysecretkey";
    System.arraycopy(more, 0, settings, 2, more.length);
    return Support.context(api, settings);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> details(HealthResult result) {
    return (Map<String, Object>) result.getDetails();
  }

  @Test
  void anApiThatAnswersIsUp() {
    MockApi api = new MockApi().reply(TWO_LISTS);
    try (ApplicationContext context = application(api)) {
      HealthResult result =
          Mono.from(context.getBean(NewsmanHealthIndicator.class).getResult()).block();

      assertEquals("newsman", result.getName());
      assertEquals(HealthStatus.UP, result.getStatus());
      assertEquals(2, details(result).get("lists"));
      assertEquals("1", details(result).get("userId"));
      assertEquals("https://api.newsman.app/v2/", details(result).get("endpoint"));
      assertEquals("list.all", api.lastRequest().operation());
      assertFalse(result.toString().contains("verysecretkey"));
      assertFalse(details(result).toString().contains("verysecretkey"));
    }
  }

  @Test
  void anApiThatRefusesTheKeyIsDown() {
    MockApi api = new MockApi().replyErrorStatus(401, 401, "The API key is not valid.");
    try (ApplicationContext context = application(api)) {
      HealthResult result = context.getBean(NewsmanHealthIndicator.class).check();

      assertEquals(HealthStatus.DOWN, result.getStatus());
      assertTrue(details(result).get("error").toString().contains("not valid"));
      assertEquals(401, ((Number) details(result).get("code")).intValue());
      assertFalse(details(result).toString().contains("verysecretkey"));
    }
  }

  @Test
  void aNetworkFailureIsDownAfterOneTry() {
    MockApi api = new MockApi().fail();
    try (ApplicationContext context = application(api)) {
      HealthResult result = context.getBean(NewsmanHealthIndicator.class).check();

      assertEquals(HealthStatus.DOWN, result.getStatus());
      assertTrue(details(result).get("error").toString().startsWith("TransportException"));
      assertEquals(1, api.requests().size());
    }
  }

  @Test
  void aRateLimitSaysNothingAboutTheHealth() {
    MockApi api = new MockApi().replyErrorStatus(429, 15, "Too many requests.");
    try (ApplicationContext context = application(api, "newsman.wait-on-rate-limit", "true")) {
      HealthResult result = context.getBean(NewsmanHealthIndicator.class).check();

      // A probe never waits the 61 seconds of a rate limit, whatever the settings say.
      assertEquals(HealthStatus.UNKNOWN, result.getStatus());
      assertEquals(1, api.requests().size());
    }
  }

  @Test
  void theAnswerIsKeptForTheTimeOfTheSettings() {
    MockApi api = new MockApi().reply(TWO_LISTS).fail();
    AtomicLong now = new AtomicLong(1_000);
    try (ApplicationContext context = application(api)) {
      NewsmanHealthIndicator indicator =
          new NewsmanHealthIndicator(
              context.getBean(app.newsman.sdk.NewsmanClient.class),
              Duration.ofSeconds(60),
              null,
              now::get);

      assertEquals(HealthStatus.UP, indicator.check().getStatus());
      now.addAndGet(Duration.ofSeconds(59).toNanos());
      assertEquals(HealthStatus.UP, indicator.check().getStatus());
      assertEquals(1, api.requests().size());

      now.addAndGet(Duration.ofSeconds(1).toNanos());
      assertEquals(HealthStatus.DOWN, indicator.check().getStatus());
      assertEquals(2, api.requests().size());
    }
  }

  @Test
  void withoutACacheEveryProbeAsks() {
    MockApi api = new MockApi().reply(TWO_LISTS).reply(TWO_LISTS);
    try (ApplicationContext context = application(api, "newsman.health.cache", "0s")) {
      NewsmanHealthIndicator indicator = context.getBean(NewsmanHealthIndicator.class);
      indicator.check();
      indicator.check();

      assertEquals(2, api.requests().size());
    }
  }

  @Test
  void theIndicatorIsOffWhenTheSettingSaysSo() {
    try (ApplicationContext context = application(null, "newsman.health.enabled", "false")) {
      assertFalse(context.containsBean(NewsmanHealthIndicator.class));
    }
  }

  @Test
  void theIndicatorNeedsAClient() {
    try (ApplicationContext context = Support.context()) {
      assertFalse(context.containsBean(NewsmanHealthIndicator.class));
    }
  }

  @Test
  void theIndicatorNeedsTheHealthEndpoint() {
    try (ApplicationContext context = application(null, "endpoints.health.enabled", "false")) {
      assertFalse(context.containsBean(NewsmanHealthIndicator.class));
    }
  }

  @Test
  void theHealthEndpointOfTheApplicationReportsNewsman() throws Exception {
    MockApi api = new MockApi().reply(TWO_LISTS);
    Map<String, Object> settings =
        Support.settings(
            "newsman.api-key", "1-verysecretkey",
            "endpoints.health.details-visible", "ANONYMOUS",
            "micronaut.server.host", "127.0.0.1",
            "micronaut.server.port", Support.freePort());
    ApplicationContext context = ApplicationContext.builder().properties(settings).build();
    context.registerSingleton(app.newsman.sdk.Transport.class, api);
    context.start();
    try (context;
        EmbeddedServer server = context.getBean(EmbeddedServer.class).start();
        HttpClient http =
            HttpClient.create(new URI("http://127.0.0.1:" + server.getPort()).toURL())) {
      String up = http.toBlocking().retrieve(HttpRequest.GET("/health"));

      assertTrue(up.contains("\"newsman\""), up);
      assertTrue(up.contains("\"lists\":2"), up);
      assertFalse(up.contains("verysecretkey"), up);
    }
  }

  @Test
  void theHealthEndpointIsDownWhenNewsmanIs() throws Exception {
    MockApi api = new MockApi().replyErrorStatus(401, 401, "The API key is not valid.");
    Map<String, Object> settings =
        Support.settings(
            "newsman.api-key", "1-verysecretkey",
            "endpoints.health.details-visible", "ANONYMOUS",
            "micronaut.server.host", "127.0.0.1",
            "micronaut.server.port", Support.freePort());
    ApplicationContext context = ApplicationContext.builder().properties(settings).build();
    context.registerSingleton(app.newsman.sdk.Transport.class, api);
    context.start();
    try (context;
        EmbeddedServer server = context.getBean(EmbeddedServer.class).start();
        HttpClient http =
            HttpClient.create(new URI("http://127.0.0.1:" + server.getPort()).toURL())) {
      int status = 200;
      String body = "";
      try {
        http.toBlocking().retrieve(HttpRequest.GET("/health"));
      } catch (HttpClientResponseException e) {
        status = e.getStatus().getCode();
        body = e.getResponse().getBody(String.class).orElse("");
      }

      assertEquals(503, status);
      assertTrue(body.contains("\"newsman\""), body);
      assertFalse(body.contains("verysecretkey"), body);
    }
  }
}
