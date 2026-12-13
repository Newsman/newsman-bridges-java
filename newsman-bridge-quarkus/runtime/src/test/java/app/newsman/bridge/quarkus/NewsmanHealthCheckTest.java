package app.newsman.bridge.quarkus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import app.newsman.sdk.testing.MockApi;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.junit.jupiter.api.Test;

class NewsmanHealthCheckTest {
  private final MockApi api = new MockApi();
  private final AtomicLong nanos = new AtomicLong(1_000);

  private NewsmanHealthCheck check(Duration cache) {
    return new NewsmanHealthCheck(api::client, cache, nanos::get);
  }

  @Test
  void itIsUpWhenNewsmanAnswers() {
    api.reply(List.of(Map.of("list_id", "12345"), Map.of("list_id", "12346")));

    HealthCheckResponse answer = check(Duration.ofSeconds(60)).call();

    assertEquals("newsman", answer.getName());
    assertEquals(HealthCheckResponse.Status.UP, answer.getStatus());
    assertEquals(2L, answer.getData().get().get("lists"));
    assertEquals("1", answer.getData().get().get("userId"));
    assertEquals("list.all", api.lastRequest().operation());
    assertFalse(answer.getData().get().toString().contains("testkey"));
  }

  @Test
  void theAnswerIsKeptForAWhile() {
    api.reply(List.of()).replyError(21, "Invalid authorization");
    NewsmanHealthCheck check = check(Duration.ofSeconds(60));

    HealthCheckResponse first = check.call();
    nanos.addAndGet(Duration.ofSeconds(59).toNanos());
    assertSame(first, check.call());
    assertEquals(1, api.requests().size());

    nanos.addAndGet(Duration.ofSeconds(1).toNanos());
    HealthCheckResponse later = check.call();
    assertEquals(HealthCheckResponse.Status.DOWN, later.getStatus());
    assertEquals(2, api.requests().size());
    assertEquals(21L, later.getData().get().get("code"));
  }

  @Test
  void withoutACacheEveryCheckAsks() {
    api.reply(List.of()).reply(List.of());
    NewsmanHealthCheck check = check(Duration.ZERO);

    check.call();
    check.call();

    assertEquals(2, api.requests().size());
  }

  @Test
  void aNetworkFailureIsDownAndIsNotTriedAgain() {
    api.fail();

    HealthCheckResponse answer = check(Duration.ZERO).call();

    assertEquals(HealthCheckResponse.Status.DOWN, answer.getStatus());
    assertTrue(answer.getData().get().get("error").toString().startsWith("TransportException"));
    assertEquals(1, api.requests().size());
  }

  @Test
  void theRateLimitSaysNothingBadAboutNewsman() {
    api.replyErrorStatus(429, 15, "Too many requests");

    HealthCheckResponse answer = check(Duration.ZERO).call();

    assertEquals(HealthCheckResponse.Status.UP, answer.getStatus());
    assertEquals(true, answer.getData().get().get("rateLimited"));
    assertEquals(1, api.requests().size());
  }

  @Test
  void anApplicationWithoutAKeyIsUp() {
    NewsmanHealthCheck check =
        new NewsmanHealthCheck(
            () -> {
              throw new NewsmanNotConfiguredException("no key");
            },
            Duration.ZERO,
            nanos::get);

    HealthCheckResponse answer = check.call();

    assertEquals(HealthCheckResponse.Status.UP, answer.getStatus());
    assertEquals(false, answer.getData().get().get("configured"));
  }

  @Test
  void aClientThatCannotBeMadeIsDown() {
    NewsmanHealthCheck check =
        new NewsmanHealthCheck(
            () -> {
              throw new IllegalArgumentException("The endpoint must be https.");
            },
            Duration.ZERO,
            nanos::get);

    HealthCheckResponse answer = check.call();

    assertEquals(HealthCheckResponse.Status.DOWN, answer.getStatus());
    assertEquals(
        "IllegalArgumentException: The endpoint must be https.",
        answer.getData().get().get("error"));
  }
}
