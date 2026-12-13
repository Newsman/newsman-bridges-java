package app.newsman.bridge.quarkus;

import app.newsman.sdk.ApiException;
import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.NewsmanException;
import app.newsman.sdk.RateLimitException;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.List;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.HealthCheckResponseBuilder;
import org.eclipse.microprofile.health.Readiness;

/**
 * The readiness check {@code newsman}: it asks NewsMAN for the lists of the account ({@code
 * list.all}, a cheap read), once, without retries, to learn whether the API answers and takes the
 * key. The answer is kept for {@code quarkus.newsman.health.cache}, so that health probes do not
 * use up the rate limit of the account.
 *
 * <ul>
 *   <li>UP: NewsMAN answered. Data: {@code userId}, {@code endpoint}, {@code lists} (how many).
 *   <li>UP with {@code rateLimited}: the account hit its rate limit, which says nothing bad
 *       about NewsMAN.
 *   <li>UP with {@code configured: false}: no API key is set, the application does not use
 *       NewsMAN.
 *   <li>DOWN: no answer, or NewsMAN refused the call (a wrong key). Data: {@code error}, {@code
 *       code}.
 * </ul>
 *
 * <p>The data never holds the API key.
 */
@Readiness
@Singleton
public final class NewsmanHealthCheck implements HealthCheck {
  /** The name of the check. */
  public static final String NAME = "newsman";

  private final Supplier<NewsmanClient> source;
  private final long cacheNanos;
  private final LongSupplier nanoClock;
  private NewsmanClient client;
  private HealthCheckResponse last;
  private long lastAt;

  /**
   * Makes the check; Quarkus calls it.
   *
   * @param client the client, looked up at the first check
   * @param config the settings of the bridge
   */
  @Inject
  public NewsmanHealthCheck(Instance<NewsmanClient> client, NewsmanConfig config) {
    this(client::get, config.health().cache(), System::nanoTime);
  }

  NewsmanHealthCheck(Supplier<NewsmanClient> source, Duration cache, LongSupplier nanoClock) {
    this.source = source;
    this.cacheNanos = cache == null || cache.isNegative() ? 0 : cache.toNanos();
    this.nanoClock = nanoClock;
  }

  /**
   * The last answer when it is fresh enough, else a new one. One caller asks at a time.
   *
   * @return the state of NewsMAN
   */
  @Override
  public synchronized HealthCheckResponse call() {
    long now = nanoClock.getAsLong();
    if (last == null || cacheNanos == 0 || now - lastAt >= cacheNanos) {
      last = ask();
      lastAt = now;
    }
    return last;
  }

  private HealthCheckResponse ask() {
    HealthCheckResponseBuilder answer = HealthCheckResponse.named(NAME);
    if (client == null) {
      try {
        // One try, and never the 61 seconds wait of a rate limit: a probe wants its answer now.
        client = source.get().toBuilder().maxRetries(0).waitOnRateLimit(false).build();
      } catch (RuntimeException e) {
        if (isNotConfigured(e)) {
          return answer.up().withData("configured", false).build();
        }
        // The client could not be made: a setting is wrong. The message never holds the key.
        return answer.down().withData("error", describe(e)).build();
      }
    }
    // The user id and the endpoint; never the API key.
    answer.withData("userId", client.userId()).withData("endpoint", client.endpoint());
    try {
      List<Object> lists = client.list().all().asList();
      return answer.up().withData("lists", lists == null ? 0 : lists.size()).build();
    } catch (RateLimitException e) {
      return answer
          .up()
          .withData("rateLimited", true)
          .withData("error", describe(e))
          .withData("code", e.code())
          .build();
    } catch (ApiException e) {
      return answer.down().withData("error", describe(e)).withData("code", e.code()).build();
    } catch (NewsmanException e) {
      return answer.down().withData("error", describe(e)).build();
    }
  }

  private static boolean isNotConfigured(Throwable failure) {
    for (Throwable t = failure; t != null; t = t.getCause()) {
      if (t instanceof NewsmanNotConfiguredException) {
        return true;
      }
    }
    return false;
  }

  // The messages of the SDK and of the bridge never hold the key.
  private static String describe(RuntimeException e) {
    return e.getClass().getSimpleName() + ": " + e.getMessage();
  }
}
