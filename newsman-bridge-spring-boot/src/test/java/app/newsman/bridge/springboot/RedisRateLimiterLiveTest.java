package app.newsman.bridge.springboot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import app.newsman.sdk.Operations;
import app.newsman.sdk.RateLimit;
import app.newsman.sdk.RateLimitException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * The script as a real Redis runs it. It needs a Redis server and is skipped without one:
 * {@code -Dnewsman.test.redis=127.0.0.1:26379}.
 */
@EnabledIfSystemProperty(named = "newsman.test.redis", matches = ".+:[0-9]+")
class RedisRateLimiterLiveTest {
  @Test
  void theScriptBooksWaitsAndRefusesOnARealRedis() throws Exception {
    String[] address = System.getProperty("newsman.test.redis").split(":");
    LettuceConnectionFactory factory =
        new LettuceConnectionFactory(
            new RedisStandaloneConfiguration(address[0], Integer.parseInt(address[1])));
    factory.afterPropertiesSet();
    try {
      StringRedisTemplate redis = new StringRedisTemplate(factory);
      String operation = null;
      RateLimit limit = null;
      for (String id : Operations.ids()) {
        RateLimit found = Operations.rateLimit(id);
        if (found != null && !found.bucket().equals("account") && found.calls() <= 20) {
          operation = id;
          limit = found;
          break;
        }
      }
      assertThat(operation).isNotNull();
      String prefix = "newsman:test:" + UUID.randomUUID() + ":";
      String key = prefix + limit.bucket();
      List<Duration> waits = new ArrayList<>();
      RedisRateLimiter pace =
          new RedisRateLimiter(redis, 1.0, Duration.ofMinutes(2), prefix).withSleeper(waits::add);
      try {
        for (int i = 0; i < limit.calls(); i++) {
          pace.acquire(operation);
        }
        assertThat(waits).isEmpty();
        assertThat(redis.opsForZSet().zCard(key)).isEqualTo((long) limit.calls());
        Long ttl = redis.getExpire(key, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertThat(ttl).isPositive().isLessThanOrEqualTo(limit.seconds() * 1000L + 1000);

        // Another limiter, as another process would have, sees the same count.
        new RedisRateLimiter(redis, 1.0, Duration.ofMinutes(2), prefix)
            .withSleeper(waits::add)
            .acquire(operation);
        assertThat(waits).hasSize(1);
        assertThat(waits.get(0))
            .isGreaterThan(Duration.ofSeconds(limit.seconds() - 2))
            .isLessThanOrEqualTo(Duration.ofSeconds(limit.seconds()));

        RedisRateLimiter impatient =
            new RedisRateLimiter(redis, 1.0, Duration.ofSeconds(1), prefix).withSleeper(waits::add);
        String limited = operation;
        RateLimitException refused =
            catchThrowableOfType(RateLimitException.class, () -> impatient.acquire(limited));
        assertThat(refused.apiMessage()).startsWith("Client-side rate limit: " + operation);
        assertThat(redis.opsForZSet().zCard(key)).isEqualTo(limit.calls() + 1L);
      } finally {
        redis.delete(key);
      }
    } finally {
      factory.destroy();
    }
  }
}
