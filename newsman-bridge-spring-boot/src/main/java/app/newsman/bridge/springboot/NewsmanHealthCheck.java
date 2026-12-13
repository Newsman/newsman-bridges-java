package app.newsman.bridge.springboot;

import app.newsman.sdk.ApiException;
import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.NewsmanException;
import app.newsman.sdk.RateLimitException;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Asks NewsMAN for the lists of the account ({@code list.all}, a cheap read) to learn whether the
 * API answers and takes the key. The answer is kept for a while, so that health probes do not
 * use up the rate limit of the account. The two health indicators (Spring Boot 3.5 and 4) share
 * it.
 */
final class NewsmanHealthCheck {
  static final String UP = "UP";
  static final String DOWN = "DOWN";
  static final String UNKNOWN = "UNKNOWN";

  /** What a check found. */
  static final class Outcome {
    final String status;
    final Map<String, Object> details;

    Outcome(String status, Map<String, Object> details) {
      this.status = status;
      this.details = Collections.unmodifiableMap(details);
    }
  }

  private final NewsmanClient client;
  private final long cacheNanos;
  private final LongSupplier nanoClock;
  private Outcome last;
  private long lastAt;

  NewsmanHealthCheck(NewsmanClient client, Duration cache) {
    this(client, cache, System::nanoTime);
  }

  NewsmanHealthCheck(NewsmanClient client, Duration cache, LongSupplier nanoClock) {
    // One try, and never the 61 seconds wait of a rate limit: a probe wants its answer now.
    this.client = client.toBuilder().maxRetries(0).waitOnRateLimit(false).build();
    this.cacheNanos = cache == null || cache.isNegative() ? 0 : cache.toNanos();
    this.nanoClock = nanoClock;
  }

  /** The last answer when it is fresh enough, else a new one. One caller asks at a time. */
  synchronized Outcome check() {
    long now = nanoClock.getAsLong();
    if (last == null || cacheNanos == 0 || now - lastAt >= cacheNanos) {
      last = ask();
      lastAt = now;
    }
    return last;
  }

  private Outcome ask() {
    Map<String, Object> details = new LinkedHashMap<>();
    // The user id and the endpoint; never the API key.
    details.put("userId", client.userId());
    details.put("endpoint", client.endpoint());
    try {
      List<Object> lists = client.list().all().asList();
      details.put("lists", lists == null ? 0 : lists.size());
      return new Outcome(UP, details);
    } catch (RateLimitException e) {
      // NewsMAN answered: the account made too many calls, which says nothing bad about it.
      details.put("error", describe(e));
      details.put("code", e.code());
      return new Outcome(UNKNOWN, details);
    } catch (ApiException e) {
      details.put("error", describe(e));
      details.put("code", e.code());
      return new Outcome(DOWN, details);
    } catch (NewsmanException e) {
      details.put("error", describe(e));
      return new Outcome(DOWN, details);
    }
  }

  // The messages of the SDK never hold the key.
  private static String describe(NewsmanException e) {
    return e.getClass().getSimpleName() + ": " + e.getMessage();
  }
}
