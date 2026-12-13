package app.newsman.bridge.springboot;

import static org.assertj.core.api.Assertions.assertThat;

import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.testing.MockApi;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

class NewsmanHealthTest {
  private static final List<Map<String, String>> LISTS =
      List.of(
          Map.of("list_id", "12345", "list_name", "Main", "list_type", "newsletter"),
          Map.of("list_id", "12346", "list_name", "Shop", "list_type", "newsletter"));

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withConfiguration(
              AutoConfigurations.of(
                  NewsmanAutoConfiguration.class, NewsmanHealthAutoConfiguration.class))
          .withUserConfiguration(MockTransport.class)
          .withPropertyValues("newsman.api-key=1-abc123secret");

  @Test
  void theIndicatorOfThisSpringBootLineIsNamedNewsmanAndReportsUp() {
    runner.run(
        context -> {
          assertThat(context).hasSingleBean(BootLine.healthIndicator());
          Object indicator = context.getBean("newsmanHealthIndicator");
          assertThat(indicator.getClass().getSimpleName())
              .isEqualTo(BootLine.BOOT4 ? "Boot4HealthIndicator" : "Boot3HealthIndicator");
          MockApi api = context.getBean(MockApi.class).reply(LISTS);

          Object health = healthOf(indicator);

          assertThat(statusOf(health)).isEqualTo("UP");
          assertThat(detailsOf(health))
              .containsEntry("userId", "1")
              .containsEntry("endpoint", NewsmanClient.DEFAULT_ENDPOINT)
              .containsEntry("lists", 2);
          assertThat(health.toString()).doesNotContain("abc123secret");
          assertThat(api.lastRequest().operation()).isEqualTo("list.all");
        });
  }

  @Test
  void aKeyNewsmanRefusesReportsDownWithoutTheKey() {
    runner.run(
        context -> {
          context.getBean(MockApi.class).replyErrorStatus(403, 403, "Invalid API Key");

          Object health = healthOf(context.getBean("newsmanHealthIndicator"));

          assertThat(statusOf(health)).isEqualTo("DOWN");
          assertThat(detailsOf(health)).containsEntry("code", 403);
          assertThat(detailsOf(health).get("error").toString())
              .startsWith("AuthenticationException: ")
              .contains("Invalid API Key");
          assertThat(health.toString()).doesNotContain("abc123secret");
        });
  }

  @Test
  void theIndicatorCanBeTurnedOff() {
    runner
        .withPropertyValues("management.health.newsman.enabled=false")
        .run(context -> assertThat(context).doesNotHaveBean("newsmanHealthIndicator"));
    runner
        .withPropertyValues("management.health.defaults.enabled=false")
        .run(context -> assertThat(context).doesNotHaveBean("newsmanHealthIndicator"));
  }

  @Test
  void withoutActuatorOrWithoutAClientThereIsNoIndicator() {
    runner
        .withClassLoader(
            new FilteredClassLoader(
                "org.springframework.boot.actuate", "org.springframework.boot.health"))
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).hasSingleBean(NewsmanClient.class);
              assertThat(context).doesNotHaveBean("newsmanHealthIndicator");
            });
    new ApplicationContextRunner()
        .withConfiguration(
            AutoConfigurations.of(
                NewsmanAutoConfiguration.class, NewsmanHealthAutoConfiguration.class))
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).doesNotHaveBean("newsmanHealthIndicator");
            });
  }

  @Test
  void anIndicatorOfTheApplicationWithTheSameNameWins() {
    runner
        .withUserConfiguration(OwnIndicator.class)
        .run(
            context ->
                assertThat(context.getBean("newsmanHealthIndicator")).isInstanceOf(String.class));
  }

  @Test
  void theAnswerIsKeptSoThatProbesDoNotUseUpTheRateLimit() {
    MockApi api = new MockApi().reply(LISTS).replyError(500, "Internal error").reply(LISTS);
    AtomicLong clock = new AtomicLong(1_000_000_000L);
    NewsmanHealthCheck check =
        new NewsmanHealthCheck(api.client(), Duration.ofSeconds(60), clock::get);

    assertThat(check.check().status).isEqualTo("UP");
    clock.addAndGet(Duration.ofSeconds(59).toNanos());
    assertThat(check.check().status).isEqualTo("UP");
    assertThat(api.requests()).hasSize(1);

    clock.addAndGet(Duration.ofSeconds(1).toNanos());
    NewsmanHealthCheck.Outcome down = check.check();
    assertThat(down.status).isEqualTo("DOWN");
    assertThat(down.details).containsEntry("code", 500);
    // One try: a probe does not wait for retries.
    assertThat(api.requests()).hasSize(2);
    assertThat(check.check()).isSameAs(down);

    clock.addAndGet(Duration.ofSeconds(61).toNanos());
    assertThat(check.check().status).isEqualTo("UP");
    assertThat(api.requests()).hasSize(3);
  }

  @Test
  void aNetworkFailureIsDownAndARateLimitIsUnknown() {
    MockApi api = new MockApi().fail().replyErrorStatus(429, 15, "Too many requests");
    NewsmanClient waiting = api.clientBuilder().waitOnRateLimit(true).build();
    NewsmanHealthCheck check = new NewsmanHealthCheck(waiting, Duration.ZERO);

    NewsmanHealthCheck.Outcome down = check.check();
    assertThat(down.status).isEqualTo("DOWN");
    assertThat(down.details.get("error").toString()).startsWith("TransportException: ");
    assertThat(down.details).doesNotContainKey("lists");

    // No wait of 61 seconds and no second try, though the client of the application has both.
    NewsmanHealthCheck.Outcome limited = check.check();
    assertThat(limited.status).isEqualTo("UNKNOWN");
    assertThat(limited.details).containsEntry("code", 15);
    assertThat(api.requests()).hasSize(2);
  }

  private static Object healthOf(Object indicator) throws Exception {
    return BootLine.healthIndicator().getMethod("health").invoke(indicator);
  }

  private static String statusOf(Object health) throws Exception {
    Object status = health.getClass().getMethod("getStatus").invoke(health);
    return (String) status.getClass().getMethod("getCode").invoke(status);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> detailsOf(Object health) throws Exception {
    return (Map<String, Object>) health.getClass().getMethod("getDetails").invoke(health);
  }

  @Configuration(proxyBeanMethods = false)
  static class MockTransport {
    @Bean
    MockApi mockApi() {
      return new MockApi();
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class OwnIndicator {
    @Bean
    String newsmanHealthIndicator() {
      return "the application's own";
    }
  }
}
