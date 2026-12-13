package app.newsman.bridge.springboot;

import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.Operations;
import app.newsman.sdk.RateLimit;
import app.newsman.sdk.RateLimitException;
import app.newsman.sdk.RateLimiter;
import app.newsman.sdk.Sleeper;
import app.newsman.sdk.SlidingWindow;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Collections;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;

/**
 * A rate limiter shared by every instance of the application, kept in Redis.
 *
 * <pre>{@code
 * RateLimiter limiter = new RedisRateLimiter(stringRedisTemplate);
 * NewsmanClient client = NewsmanClient.builder(token).rateLimiter(limiter).build();
 * }</pre>
 *
 * <p>The limiter of the SDK ({@code MemoryRateLimiter}) counts the calls of one process. An
 * application that runs on several machines needs the count where all of them see it. A call
 * that would pass the limit of its operation, or of the account, waits for a free place; one
 * that would wait longer than the longest wait fails with a {@link RateLimitException} and is
 * not counted.
 *
 * <p>The keys and the script are those of the NewsMAN bridges for other languages, so
 * applications in several languages can share one count. Needs Redis 5 or newer. The limiter
 * is safe for use by many threads at once.
 */
public final class RedisRateLimiter implements RateLimiter {
  /** What is put before every Redis key, unless another prefix is given. */
  public static final String DEFAULT_KEY_PREFIX = "newsman:rate:";

  /**
   * The script. One call is one member of a sorted set, scored with the moment it is sent
   * (Redis's own clock, in milliseconds, so the machines need not agree on the time). The script
   * drops what left the window, works out how long the new call has to wait for a free place,
   * and books it at that moment. All of it is one step for Redis: two processes cannot take the
   * same place. It returns the wait in milliseconds, or minus the wait when that is longer than
   * accepted (nothing is booked then).
   */
  static final String SCRIPT =
      "local time = redis.call('TIME')\n"
          + "local now = time[1] * 1000 + math.floor(time[2] / 1000)\n"
          + "local window = tonumber(ARGV[1])\n"
          + "local allowed = tonumber(ARGV[2])\n"
          + "local max_wait = tonumber(ARGV[3])\n"
          + "redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', now - window)\n"
          + "local count = redis.call('ZCARD', KEYS[1])\n"
          + "local wait = 0\n"
          + "if count >= allowed then\n"
          + "  local oldest = redis.call('ZRANGE', KEYS[1], count - allowed, count - allowed,"
          + " 'WITHSCORES')\n"
          + "  wait = tonumber(oldest[2]) + window - now\n"
          + "  if wait < 0 then wait = 0 end\n"
          + "  if wait > max_wait then return -wait end\n"
          + "end\n"
          + "redis.call('ZADD', KEYS[1], now + wait, ARGV[4])\n"
          + "redis.call('PEXPIRE', KEYS[1], window + wait + 1000)\n"
          + "return wait\n";

  private static final RedisScript<Long> REDIS_SCRIPT =
      new DefaultRedisScript<>(SCRIPT, Long.class);
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final char[] HEX = "0123456789abcdef".toCharArray();
  private static final Sleeper THREAD_SLEEP = duration -> Thread.sleep(duration.toMillis());

  private final StringRedisTemplate redis;
  private final SlidingWindow window;
  private final String keyPrefix;
  private final Sleeper sleeper;

  /**
   * Makes a limiter that may use every limit in full, waits up to 2 minutes before a call and
   * writes its keys under {@value #DEFAULT_KEY_PREFIX}.
   *
   * @param redis the Redis of the application
   * @throws InvalidArgumentException when there is no Redis
   */
  public RedisRateLimiter(StringRedisTemplate redis) {
    this(redis, 1.0, Duration.ofMinutes(2), DEFAULT_KEY_PREFIX);
  }

  /**
   * Makes a limiter.
   *
   * @param redis the Redis of the application
   * @param share the part of every limit this application may use, above 0 and up to 1 (another
   *     application on the same account: give each a part)
   * @param maxWait the longest wait before one call; a longer one fails with a {@link
   *     RateLimitException}
   * @param keyPrefix put before every Redis key; give each NewsMAN account its own when several
   *     accounts share one Redis
   * @throws InvalidArgumentException when a setting cannot be used
   */
  public RedisRateLimiter(
      StringRedisTemplate redis, double share, Duration maxWait, String keyPrefix) {
    this(redis, share, maxWait, keyPrefix, THREAD_SLEEP);
  }

  private RedisRateLimiter(
      StringRedisTemplate redis,
      double share,
      Duration maxWait,
      String keyPrefix,
      Sleeper sleeper) {
    if (redis == null) {
      throw new InvalidArgumentException("RedisRateLimiter needs a StringRedisTemplate.");
    }
    if (keyPrefix == null || keyPrefix.isEmpty()) {
      throw new InvalidArgumentException("The key prefix of RedisRateLimiter must not be empty.");
    }
    this.redis = redis;
    this.window = new SlidingWindow(share, maxWait);
    this.keyPrefix = keyPrefix;
    this.sleeper = sleeper;
  }

  /**
   * A copy of this limiter that waits another way; tests use it to run without waiting.
   *
   * @param sleeper the wait; null for {@link Thread#sleep}
   * @return the new limiter; this one is not changed
   */
  public RedisRateLimiter withSleeper(Sleeper sleeper) {
    return new RedisRateLimiter(
        redis,
        window.share(),
        window.maxWait(),
        keyPrefix,
        sleeper == null ? THREAD_SLEEP : sleeper);
  }

  /**
   * What is put before every Redis key.
   *
   * @return the prefix
   */
  public String keyPrefix() {
    return keyPrefix;
  }

  /**
   * The part of every limit this application may use.
   *
   * @return the share
   */
  public double share() {
    return window.share();
  }

  /**
   * The longest wait before one call.
   *
   * @return the wait
   */
  public Duration maxWait() {
    return window.maxWait();
  }

  /**
   * Waits until the operation may be called.
   *
   * @param operation the operation about to be called, for example {@code
   *     subscriber.saveSubscribe}
   * @throws RateLimitException with status 0 when the wait would be longer than the longest
   *     wait; the call is not counted
   * @throws InterruptedException when the thread is interrupted while it waits
   */
  @Override
  public void acquire(String operation) throws InterruptedException {
    RateLimit limit = Operations.rateLimit(operation);
    if (limit == null) {
      return;
    }
    int allowed = window.allowed(limit);
    Long answer =
        redis.execute(
            REDIS_SCRIPT,
            Collections.singletonList(keyPrefix + limit.bucket()),
            Long.toString(limit.seconds() * 1000L),
            Integer.toString(allowed),
            Long.toString((window.maxWait().toNanos() + 999_999) / 1_000_000),
            member());
    long milliseconds = answer == null ? 0 : answer;
    if (milliseconds < 0) {
      throw SlidingWindow.clientSideLimit(
          operation, limit, allowed, Duration.ofMillis(-milliseconds));
    }
    if (milliseconds > 0) {
      sleeper.sleep(Duration.ofMillis(milliseconds));
    }
  }

  /** The name of one call in the sorted set: 32 hexadecimal digits at random. */
  private static String member() {
    byte[] bytes = new byte[16];
    RANDOM.nextBytes(bytes);
    char[] text = new char[32];
    for (int i = 0; i < bytes.length; i++) {
      text[2 * i] = HEX[(bytes[i] >> 4) & 0xf];
      text[2 * i + 1] = HEX[bytes[i] & 0xf];
    }
    return new String(text);
  }

  /** The key prefix and the share. */
  @Override
  public String toString() {
    return "RedisRateLimiter{keyPrefix: " + keyPrefix + ", share: " + window.share() + "}";
  }
}
