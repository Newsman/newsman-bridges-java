package app.newsman.bridge.quarkus;

import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;
import java.time.Duration;
import java.util.Optional;
import java.util.OptionalLong;

/** The settings of the bridge that are read when the application starts. */
@ConfigMapping(prefix = "quarkus.newsman")
@ConfigRoot(phase = ConfigPhase.RUN_TIME)
public interface NewsmanConfig {
  /**
   * The API key of the NewsMAN account (Settings, API), written with the user id in front:
   * {@code <user id>-<api key>}; the key alone when {@code quarkus.newsman.user-id} is set.
   *
   * @return the key, when one is set
   */
  Optional<String> apiKey();

  /**
   * The user id of the NewsMAN account, when it is not part of the API key.
   *
   * @return the user id, when one is set
   */
  Optional<String> userId();

  /**
   * The list the mailer sends from.
   *
   * @return the list id, when one is set
   */
  OptionalLong listId();

  /**
   * The address of the NewsMAN API.
   *
   * @return the endpoint
   */
  @WithDefault("https://api.newsman.app/v2/")
  String endpoint();

  /**
   * How long one API call may take.
   *
   * @return the timeout
   */
  @WithDefault("30S")
  Duration timeout();

  /**
   * How many times a failed call that is safe to repeat is tried again.
   *
   * @return the number of retries
   */
  @WithDefault("2")
  int maxRetries();

  /**
   * The wait before the first retry; it doubles for each next one.
   *
   * @return the wait
   */
  @WithDefault("500ms")
  Duration retryDelay();

  /**
   * Whether a call that hit the rate limit of the account waits 61 seconds and is tried once
   * more.
   *
   * @return true to wait
   */
  @WithDefault("false")
  boolean waitOnRateLimit();

  /**
   * Text added to the User-Agent header of the API calls.
   *
   * @return the text
   */
  @WithDefault(BridgeVersion.USER_AGENT)
  String userAgentSuffix();

  /**
   * The mailer.
   *
   * @return its settings
   */
  Mail mail();

  /**
   * The webhook route.
   *
   * @return its settings
   */
  Webhook webhook();

  /**
   * The tracking script.
   *
   * @return its settings
   */
  Tracking tracking();

  /**
   * The health check.
   *
   * @return its settings
   */
  Health health();

  /** The settings of the mailer. */
  interface Mail {
    /**
     * The SMTP account of the list, when the list has several (the ID shown with the SMTP
     * settings in NewsMAN).
     *
     * @return the account id, when one is set
     */
    Optional<String> smtpAccountId();
  }

  /** The settings of the webhook route that are read when the application starts. */
  interface Webhook {
    /**
     * A long random text the webhook URL carries as its {@code secret} query parameter. Without
     * it the route answers 404 to every call.
     *
     * @return the secret, when one is set
     */
    Optional<String> secret();

    /**
     * The largest webhook body read, in bytes.
     *
     * @return the limit
     */
    @WithDefault("5000000")
    long maxBytes();
  }

  /** The settings of the tracking script. */
  interface Tracking {
    /**
     * The remarketing id of the list, from the NewsMAN account (Settings, Remarketing).
     *
     * @return the remarketing id, when one is set
     */
    Optional<String> remarketingId();

    /**
     * The first part of the remarketing id, when the four parts are set one by one.
     *
     * @return the site id, when one is set
     */
    Optional<String> siteId();

    /**
     * The second part of the remarketing id; {@code quarkus.newsman.list-id} when it is not set.
     *
     * @return the list id, when one is set
     */
    Optional<String> listId();

    /**
     * The third part of the remarketing id.
     *
     * @return the form id, when one is set
     */
    Optional<String> formId();

    /**
     * The fourth part of the remarketing id.
     *
     * @return the hash, when one is set
     */
    Optional<String> controlListHash();

    /**
     * Another https address to load the tracking script from (a first-party proxy).
     *
     * @return the address, when one is set
     */
    Optional<String> scriptHost();

    /**
     * The currency of the prices on the pages, for example {@code EUR}.
     *
     * @return the currency code, when one is set
     */
    Optional<String> currency();
  }

  /** The settings of the health check that are read when the application starts. */
  interface Health {
    /**
     * How long the health check keeps an answer of NewsMAN, so that health probes do not use up
     * the rate limit of the account.
     *
     * @return how long an answer is kept
     */
    @WithDefault("60S")
    Duration cache();
  }
}
