package app.newsman.bridge.springboot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.Operations;
import app.newsman.sdk.RateLimit;
import app.newsman.sdk.RateLimitException;
import app.newsman.sdk.RateLimiter;
import app.newsman.sdk.testing.MockApi;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;

class RedisRateLimiterTest {
  private FakeRedis redis;
  private List<Duration> waits;
  private String operation;
  private RateLimit limit;

  @BeforeEach
  void setUp() {
    redis = new FakeRedis();
    waits = new ArrayList<>();
    // An operation with a small limit of its own.
    for (String id : Operations.ids()) {
      RateLimit found = Operations.rateLimit(id);
      if (found != null && !found.bucket().equals("account") && found.calls() <= 20) {
        operation = id;
        limit = found;
        break;
      }
    }
    assertThat(operation).as("an operation with a small limit of its own").isNotNull();
  }

  private RedisRateLimiter limiter() {
    return limiter(1.0, Duration.ofMinutes(2), RedisRateLimiter.DEFAULT_KEY_PREFIX);
  }

  private RedisRateLimiter limiter(double share, Duration maxWait, String prefix) {
    return new RedisRateLimiter(redis, share, maxWait, prefix).withSleeper(waits::add);
  }

  @Test
  void callsInsideTheLimitDoNotWait() throws Exception {
    RedisRateLimiter pace = limiter();
    for (int i = 0; i < limit.calls(); i++) {
      pace.acquire(operation);
    }

    assertThat(waits).isEmpty();
    assertThat(redis.sets.get("newsman:rate:" + limit.bucket())).hasSize(limit.calls());
  }

  @Test
  void theScriptGetsTheKeyAndTheArgumentsTheOtherBridgesSend() throws Exception {
    limiter().acquire(operation);

    FakeRedis.Call call = redis.calls.get(0);
    assertThat(call.script()).isEqualTo(RedisRateLimiter.SCRIPT);
    assertThat(call.key()).isEqualTo("newsman:rate:" + limit.bucket());
    assertThat(call.arguments().get(0)).isEqualTo(Long.toString(limit.seconds() * 1000L));
    assertThat(call.arguments().get(1)).isEqualTo(Integer.toString(limit.calls()));
    assertThat(call.arguments().get(2)).isEqualTo("120000");
    assertThat(call.arguments().get(3)).matches("[0-9a-f]{32}");
    assertThat(redis.expiry.get(call.key())).isEqualTo(limit.seconds() * 1000L + 1000);

    limiter().acquire(operation);
    assertThat(redis.calls.get(1).arguments().get(3)).isNotEqualTo(call.arguments().get(3));
  }

  @Test
  void theCallOverTheLimitWaitsUntilTheOldestCallLeavesTheWindow() throws Exception {
    RedisRateLimiter pace = limiter();
    for (int i = 0; i < limit.calls(); i++) {
      pace.acquire(operation);
    }
    redis.now += 1000;

    pace.acquire(operation);
    pace.acquire(operation);

    // The second one is booked behind the second oldest call: the same wait, not double.
    Duration expected = Duration.ofSeconds(limit.seconds() - 1);
    assertThat(waits).containsExactly(expected, expected);
  }

  @Test
  void thePlaceAfterAFullWindowIsBookedOneWindowLater() throws Exception {
    RedisRateLimiter pace = limiter(1.0, Duration.ofDays(1), "newsman:rate:");
    for (int i = 0; i < limit.calls() * 2; i++) {
      pace.acquire(operation);
    }

    pace.acquire(operation);

    assertThat(waits.get(waits.size() - 1)).isEqualTo(Duration.ofSeconds(limit.seconds() * 2L));
  }

  @Test
  void aCallThatLeftTheWindowFreesItsPlace() throws Exception {
    RedisRateLimiter pace = limiter();
    for (int i = 0; i < limit.calls(); i++) {
      pace.acquire(operation);
    }
    redis.now += limit.seconds() * 1000L;

    pace.acquire(operation);

    assertThat(waits).isEmpty();
  }

  @Test
  void twoLimitersShareTheCountThroughRedis() throws Exception {
    RedisRateLimiter first = limiter();
    RedisRateLimiter second = limiter();
    for (int i = 0; i < limit.calls(); i++) {
      first.acquire(operation);
    }

    second.acquire(operation);

    assertThat(waits).hasSize(1);
  }

  @Test
  void accountsWithTheirOwnPrefixDoNotShareTheCount() throws Exception {
    RedisRateLimiter first = limiter(1.0, Duration.ofMinutes(2), "shop1:");
    RedisRateLimiter second = limiter(1.0, Duration.ofMinutes(2), "shop2:");
    for (int i = 0; i < limit.calls(); i++) {
      first.acquire(operation);
    }

    second.acquire(operation);

    assertThat(waits).isEmpty();
    assertThat(redis.sets).containsOnlyKeys("shop1:" + limit.bucket(), "shop2:" + limit.bucket());
  }

  @Test
  void aWaitLongerThanAcceptedIsRefusedAndBooksNothing() throws Exception {
    RedisRateLimiter pace = limiter(1.0, Duration.ofSeconds(1), "newsman:rate:");
    for (int i = 0; i < limit.calls(); i++) {
      pace.acquire(operation);
    }

    RateLimitException refused =
        catchThrowableOfType(RateLimitException.class, () -> pace.acquire(operation));

    assertThat(refused.apiMessage())
        .startsWith(
            "Client-side rate limit: " + operation + " allows " + limit.calls() + " calls per ");
    assertThat(refused.status()).isZero();
    assertThat(refused.isClientSide()).isTrue();
    assertThat(waits).isEmpty();
    assertThat(redis.sets.get("newsman:rate:" + limit.bucket())).hasSize(limit.calls());
  }

  @Test
  void aShareLowersTheLimit() throws Exception {
    RedisRateLimiter pace = limiter(0.5, Duration.ofMinutes(2), "newsman:rate:");
    int half = Math.max(1, limit.calls() / 2);
    for (int i = 0; i < half; i++) {
      pace.acquire(operation);
    }
    assertThat(waits).isEmpty();

    pace.acquire(operation);

    assertThat(waits).hasSize(1);
    assertThat(redis.calls.get(0).arguments().get(1)).isEqualTo(Integer.toString(half));
  }

  @Test
  void anOperationWithoutALimitTouchesNothing() throws Exception {
    String exempt =
        Operations.ids().stream()
            .filter(id -> Operations.rateLimit(id) == null)
            .findFirst()
            .orElse(null);
    org.junit.jupiter.api.Assumptions.assumeTrue(exempt != null, "no operation is exempt");

    limiter().acquire(exempt);

    assertThat(redis.calls).isEmpty();
  }

  @Test
  void theClientAsksTheLimiterBeforeEveryCall() {
    MockApi api = new MockApi().reply(List.of()).reply(List.of());
    NewsmanClient client = api.clientBuilder().rateLimiter(limiter()).build();

    client.list().all();
    client.list().all();

    RateLimit listAll = Operations.rateLimit("list.all");
    assertThat(redis.sets.get("newsman:rate:" + listAll.bucket())).hasSize(2);
  }

  @Test
  void badSettingsAreRefused() {
    assertThatThrownBy(() -> new RedisRateLimiter(null))
        .isInstanceOf(InvalidArgumentException.class);
    assertThatThrownBy(() -> new RedisRateLimiter(redis, 1.0, Duration.ofMinutes(2), ""))
        .isInstanceOf(InvalidArgumentException.class);
    assertThatThrownBy(() -> new RedisRateLimiter(redis, 2, Duration.ofMinutes(2), "p:"))
        .isInstanceOf(InvalidArgumentException.class);
    assertThatThrownBy(() -> new RedisRateLimiter(redis, 1.0, Duration.ofSeconds(-1), "p:"))
        .isInstanceOf(InvalidArgumentException.class);
    assertThat(limiter().toString()).contains("newsman:rate:");
  }

  // The auto-configuration.

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(NewsmanAutoConfiguration.class))
          .withUserConfiguration(MockTransport.class)
          .withPropertyValues("newsman.api-key=1-abc123");

  @Test
  void turnedOnTheClientIsPacedThroughTheRedisOfTheApplication() {
    runner
        .withUserConfiguration(Redis.class)
        .withPropertyValues(
            "newsman.rate-limiter.redis.enabled=true",
            "newsman.rate-limiter.redis.share=0.5",
            "newsman.rate-limiter.redis.max-wait=30s",
            "newsman.rate-limiter.redis.key-prefix=shop:")
        .run(
            context -> {
              RedisRateLimiter made = context.getBean(RedisRateLimiter.class);
              assertThat(made.share()).isEqualTo(0.5);
              assertThat(made.maxWait()).isEqualTo(Duration.ofSeconds(30));
              assertThat(made.keyPrefix()).isEqualTo("shop:");

              context.getBean(MockApi.class).reply(List.of());
              context.getBean(NewsmanClient.class).list().all();
              FakeRedis fake = context.getBean(FakeRedis.class);
              assertThat(fake.calls).hasSize(1);
              assertThat(fake.calls.get(0).key()).startsWith("shop:");
            });
  }

  @Test
  void itIsOffByDefaultAndWithoutRedis() {
    runner
        .withUserConfiguration(Redis.class)
        .run(context -> assertThat(context).doesNotHaveBean(RateLimiter.class));
    runner
        .withPropertyValues("newsman.rate-limiter.redis.enabled=true")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).doesNotHaveBean(RateLimiter.class);
            });
    runner
        .withUserConfiguration(Redis.class)
        .withClassLoader(new FilteredClassLoader("org.springframework.data.redis"))
        .withPropertyValues("newsman.rate-limiter.redis.enabled=true")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).doesNotHaveBean(RateLimiter.class);
              assertThat(context).hasSingleBean(NewsmanClient.class);
            });
  }

  @Test
  void aRateLimiterOfTheApplicationWins() {
    runner
        .withUserConfiguration(Redis.class, OwnLimiter.class)
        .withPropertyValues("newsman.rate-limiter.redis.enabled=true")
        .run(
            context -> {
              assertThat(context).hasSingleBean(RateLimiter.class);
              assertThat(context).doesNotHaveBean(RedisRateLimiter.class);
            });
  }

  @Test
  void theRedisConnectionSpringBootMakesIsFoundWhateverTheOrderOfTheConfigurations() {
    // Lettuce connects at its first command, so no Redis is needed to start the context.
    new ApplicationContextRunner()
        .withConfiguration(
            AutoConfigurations.of(
                NewsmanAutoConfiguration.class, BootLine.redisAutoConfiguration()))
        .withUserConfiguration(MockTransport.class)
        .withPropertyValues(
            "newsman.api-key=1-abc123",
            "newsman.rate-limiter.redis.enabled=true",
            "spring.data.redis.port=1")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).hasSingleBean(RedisConnectionFactory.class);
              assertThat(context).hasSingleBean(RedisRateLimiter.class);
            });
  }

  @Configuration(proxyBeanMethods = false)
  static class MockTransport {
    @Bean
    MockApi mockApi() {
      return new MockApi();
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class Redis {
    @Bean
    FakeRedis stringRedisTemplate() {
      return new FakeRedis();
    }

    @Bean
    RedisConnectionFactory redisConnectionFactory() {
      // Never asked for a connection: the fake template answers the script itself.
      return (RedisConnectionFactory)
          java.lang.reflect.Proxy.newProxyInstance(
              RedisConnectionFactory.class.getClassLoader(),
              new Class<?>[] {RedisConnectionFactory.class},
              (proxy, method, args) -> {
                throw new UnsupportedOperationException(method.getName());
              });
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class OwnLimiter {
    @Bean
    RateLimiter ownLimiter() {
      return operation -> {};
    }
  }

}
