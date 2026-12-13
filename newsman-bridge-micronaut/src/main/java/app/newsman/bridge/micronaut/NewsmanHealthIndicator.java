package app.newsman.bridge.micronaut;

import app.newsman.sdk.ApiException;
import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.NewsmanException;
import app.newsman.sdk.RateLimitException;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.async.publisher.AsyncSingleResultPublisher;
import io.micronaut.health.HealthStatus;
import io.micronaut.management.endpoint.health.HealthEndpoint;
import io.micronaut.management.health.indicator.HealthIndicator;
import io.micronaut.management.health.indicator.HealthResult;
import io.micronaut.scheduling.TaskExecutors;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.function.LongSupplier;
import org.reactivestreams.Publisher;

/**
 * Reports NewsMAN in the health endpoint of the application, under the name {@code newsman},
 * when Micronaut Management is present and {@code newsman.health.enabled} is not false.
 *
 * <p>It asks NewsMAN for the lists of the account ({@code list.all}, a cheap read) to learn
 * whether the API answers and takes the key: UP when it does, DOWN when the call fails, UNKNOWN
 * when the account hit its rate limit. The answer is kept for {@code newsman.health.cache}
 * (default 60 seconds), so that health probes do not use up the rate limit of the account. The
 * details hold the user id, the endpoint and the number of lists, or the error; never the API
 * key.
 *
 * <p>The indicator is safe for use by many threads at once.
 */
@Singleton
@Requires(classes = HealthIndicator.class)
@Requires(beans = {HealthEndpoint.class, NewsmanClient.class})
@Requires(property = "newsman.health.enabled", notEquals = "false")
public final class NewsmanHealthIndicator implements HealthIndicator {
  /** The name of the indicator. */
  public static final String NAME = "newsman";

  private final NewsmanClient client;
  private final ExecutorService executorService;
  private final long cacheNanos;
  private final LongSupplier nanoClock;
  private HealthResult last;
  private long lastAt;

  /**
   * Makes the indicator.
   *
   * @param client the client
   * @param configuration the settings of the bridge
   * @param executorService where the call to NewsMAN runs: Micronaut's I/O executor
   */
  @Inject
  public NewsmanHealthIndicator(
      NewsmanClient client,
      NewsmanConfiguration configuration,
      @Named(TaskExecutors.IO) ExecutorService executorService) {
    this(client, configuration.getHealth().getCache(), executorService, System::nanoTime);
  }

  NewsmanHealthIndicator(
      NewsmanClient client,
      Duration cache,
      ExecutorService executorService,
      LongSupplier nanoClock) {
    // One try, and never the 61 seconds wait of a rate limit: a probe wants its answer now.
    this.client = client.toBuilder().maxRetries(0).waitOnRateLimit(false).build();
    this.executorService = executorService;
    this.cacheNanos = cache == null || cache.isNegative() ? 0 : cache.toNanos();
    this.nanoClock = nanoClock;
  }

  /**
   * The health of NewsMAN, asked on the I/O executor.
   *
   * @return a publisher of one result
   */
  @Override
  public Publisher<HealthResult> getResult() {
    return new AsyncSingleResultPublisher<>(executorService, this::check);
  }

  /**
   * The health of NewsMAN, asked now on the thread of the caller: the last answer when it is
   * fresh enough, else a new one. One caller asks at a time.
   *
   * @return the result
   */
  public synchronized HealthResult check() {
    long now = nanoClock.getAsLong();
    if (last == null || cacheNanos == 0 || now - lastAt >= cacheNanos) {
      last = ask();
      lastAt = now;
    }
    return last;
  }

  private HealthResult ask() {
    Map<String, Object> details = new LinkedHashMap<>();
    // The user id and the endpoint; never the API key.
    details.put("userId", client.userId());
    details.put("endpoint", client.endpoint());
    HealthStatus status;
    try {
      List<Object> lists = client.list().all().asList();
      details.put("lists", lists == null ? 0 : lists.size());
      status = HealthStatus.UP;
    } catch (RateLimitException e) {
      // NewsMAN answered: the account made too many calls, which says nothing bad about it.
      details.put("error", describe(e));
      details.put("code", e.code());
      status = HealthStatus.UNKNOWN;
    } catch (ApiException e) {
      details.put("error", describe(e));
      details.put("code", e.code());
      status = HealthStatus.DOWN;
    } catch (NewsmanException e) {
      details.put("error", describe(e));
      status = HealthStatus.DOWN;
    }
    return HealthResult.builder(NAME, status).details(details).build();
  }

  // The messages of the SDK never hold the key.
  private static String describe(NewsmanException e) {
    return e.getClass().getSimpleName() + ": " + e.getMessage();
  }
}
