package app.newsman.bridge.springboot;

import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.NewsmanClient;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The settings of the bridge, under {@code newsman} in the application's configuration.
 *
 * <pre>{@code
 * newsman.api-key=1-0123456789abcdef
 * newsman.list-id=12345
 * }</pre>
 *
 * <p>The API key and the webhook secret are never part of {@link #toString()}.
 */
@ConfigurationProperties(prefix = "newsman")
public final class NewsmanProperties {
  /**
   * The API key of the NewsMAN account (Settings, API), written with the user id in front: the
   * user id, a dash, the key. The key alone when newsman.user-id is set. Without a key the bridge
   * makes no client.
   */
  private String apiKey;

  /** The numeric user id of the NewsMAN account, when newsman.api-key holds the key alone. */
  private String userId;

  /** The list the mail sender and the subscriber helper use. */
  private Long listId;

  /** The address of the NewsMAN API. */
  private String endpoint = "https://api.newsman.app/v2/";

  /** How long one API call may take. */
  private Duration timeout = Duration.ofSeconds(30);

  /** How many times a failed call that is safe to repeat is tried again; 0 for never. */
  private int maxRetries = 2;

  /** The wait before the first retry; it doubles for each next one. */
  private Duration retryDelay = Duration.ofMillis(500);

  /**
   * Whether a call that hit the rate limit of the account waits 61 seconds and is tried once
   * more.
   */
  private boolean waitOnRateLimit;

  /** Text added to the User-Agent header of the API calls. */
  private String userAgentSuffix = "newsman-bridge-spring-boot/1.0.0";

  private final Mail mail = new Mail();

  private final Webhook webhook = new Webhook();

  private final Tracking tracking = new Tracking();

  private final RateLimiter rateLimiter = new RateLimiter();

  private final Health health = new Health();

  /** Makes the settings with their defaults. */
  public NewsmanProperties() {}

  /**
   * The API key, with the user id in front unless {@link #getUserId()} gives it.
   *
   * @return the key; null when it is not set
   */
  public String getApiKey() {
    return apiKey;
  }

  /**
   * Sets the API key.
   *
   * @param apiKey "&lt;user id&gt;-&lt;api key&gt;", or the key alone when the user id is set
   */
  public void setApiKey(String apiKey) {
    this.apiKey = apiKey;
  }

  /**
   * The user id of the NewsMAN account.
   *
   * @return the user id; null when the API key carries it
   */
  public String getUserId() {
    return userId;
  }

  /**
   * Sets the user id of the NewsMAN account.
   *
   * @param userId the numeric user id
   */
  public void setUserId(String userId) {
    this.userId = userId;
  }

  /**
   * The list the mail sender and the subscriber helper use.
   *
   * @return the list id; null when it is not set
   */
  public Long getListId() {
    return listId;
  }

  /**
   * Sets the list the mail sender and the subscriber helper use.
   *
   * @param listId the list id
   */
  public void setListId(Long listId) {
    this.listId = listId;
  }

  /**
   * The address of the NewsMAN API.
   *
   * @return the endpoint
   */
  public String getEndpoint() {
    return endpoint;
  }

  /**
   * Sets the address of the NewsMAN API.
   *
   * @param endpoint an https URL
   */
  public void setEndpoint(String endpoint) {
    this.endpoint = endpoint;
  }

  /**
   * How long one API call may take.
   *
   * @return the timeout
   */
  public Duration getTimeout() {
    return timeout;
  }

  /**
   * Sets how long one API call may take.
   *
   * @param timeout the timeout, above zero
   */
  public void setTimeout(Duration timeout) {
    this.timeout = timeout;
  }

  /**
   * How many times a failed call that is safe to repeat is tried again.
   *
   * @return the number of retries
   */
  public int getMaxRetries() {
    return maxRetries;
  }

  /**
   * Sets how many times a failed call that is safe to repeat is tried again.
   *
   * @param maxRetries zero or more
   */
  public void setMaxRetries(int maxRetries) {
    this.maxRetries = maxRetries;
  }

  /**
   * The wait before the first retry.
   *
   * @return the wait
   */
  public Duration getRetryDelay() {
    return retryDelay;
  }

  /**
   * Sets the wait before the first retry.
   *
   * @param retryDelay zero or more
   */
  public void setRetryDelay(Duration retryDelay) {
    this.retryDelay = retryDelay;
  }

  /**
   * Whether a call that hit the rate limit of the account waits and is tried once more.
   *
   * @return true when it waits
   */
  public boolean isWaitOnRateLimit() {
    return waitOnRateLimit;
  }

  /**
   * Sets whether a call that hit the rate limit of the account waits and is tried once more.
   *
   * @param waitOnRateLimit true to wait 61 seconds and try once more
   */
  public void setWaitOnRateLimit(boolean waitOnRateLimit) {
    this.waitOnRateLimit = waitOnRateLimit;
  }

  /**
   * The text added to the User-Agent header of the API calls.
   *
   * @return the text
   */
  public String getUserAgentSuffix() {
    return userAgentSuffix;
  }

  /**
   * Sets the text added to the User-Agent header of the API calls.
   *
   * @param userAgentSuffix plain ASCII text; empty for none
   */
  public void setUserAgentSuffix(String userAgentSuffix) {
    this.userAgentSuffix = userAgentSuffix;
  }

  /**
   * The settings of the mail sender, {@code newsman.mail.*}.
   *
   * @return the settings
   */
  public Mail getMail() {
    return mail;
  }

  /**
   * The settings of the webhook endpoint, {@code newsman.webhook.*}.
   *
   * @return the settings
   */
  public Webhook getWebhook() {
    return webhook;
  }

  /**
   * The settings of the tracking script, {@code newsman.tracking.*}.
   *
   * @return the settings
   */
  public Tracking getTracking() {
    return tracking;
  }

  /**
   * The settings of the rate limiter, {@code newsman.rate-limiter.*}.
   *
   * @return the settings
   */
  public RateLimiter getRateLimiter() {
    return rateLimiter;
  }

  /**
   * The settings of the health indicator, {@code newsman.health.*}.
   *
   * @return the settings
   */
  public Health getHealth() {
    return health;
  }

  /**
   * Tells whether an API key is set.
   *
   * @return true when {@code newsman.api-key} holds text
   */
  public boolean hasApiKey() {
    return !text(apiKey).isEmpty();
  }

  /**
   * Starts a client from these settings: the key, the endpoint, the timeout, the retries and the
   * User-Agent text. The bridge makes its client with it; use it for a second client that
   * differs in a setting.
   *
   * <pre>{@code
   * NewsmanClient slow = properties.clientBuilder().timeout(Duration.ofMinutes(2)).build();
   * }</pre>
   *
   * @return the builder
   * @throws InvalidArgumentException when no key is set, or a setting cannot be used; the
   *     message never holds the key
   */
  public NewsmanClient.Builder clientBuilder() {
    if (!hasApiKey()) {
      throw new InvalidArgumentException(
          "NewsMAN is not configured: set newsman.api-key to \"<user id>-<api key>\", from the"
              + " NewsMAN account, Settings > API.");
    }
    return clientBuilder(token());
  }

  /** Starts a client with the given token and the other settings. */
  NewsmanClient.Builder clientBuilder(String token) {
    NewsmanClient.Builder builder = NewsmanClient.builder(token);
    if (!text(endpoint).isEmpty()) {
      builder.endpoint(text(endpoint));
    }
    if (timeout != null) {
      builder.timeout(timeout);
    }
    if (retryDelay != null) {
      builder.retryDelay(retryDelay);
    }
    return builder
        .maxRetries(maxRetries)
        .waitOnRateLimit(waitOnRateLimit)
        .userAgentSuffix(text(userAgentSuffix));
  }

  /** The key as the SDK takes it: the user id, a dash, the key. */
  private String token() {
    String key = text(apiKey);
    String user = text(userId);
    // A key that already carries the user id is taken as it is.
    return user.isEmpty() || key.indexOf('-') >= 0 ? key : user + "-" + key;
  }

  /** The settings without the API key and the webhook secret. */
  @Override
  public String toString() {
    return "NewsmanProperties{apiKey: "
        + masked(apiKey)
        + ", userId: "
        + userId
        + ", listId: "
        + listId
        + ", endpoint: "
        + endpoint
        + ", timeout: "
        + timeout
        + ", maxRetries: "
        + maxRetries
        + ", retryDelay: "
        + retryDelay
        + ", waitOnRateLimit: "
        + waitOnRateLimit
        + ", userAgentSuffix: "
        + userAgentSuffix
        + ", mail: "
        + mail
        + ", webhook: "
        + webhook
        + ", tracking: "
        + tracking
        + ", rateLimiter: "
        + rateLimiter
        + ", health: "
        + health
        + "}";
  }

  static String text(String value) {
    return value == null ? "" : value.trim();
  }

  private static String masked(String secret) {
    return text(secret).isEmpty() ? "(not set)" : "***";
  }

  /** The settings of the mail sender. */
  public static final class Mail {
    /**
     * Whether the JavaMailSender of the application sends through NewsMAN. It needs
     * newsman.list-id.
     */
    private boolean enabled;

    /** The SMTP account of the list to send through, when the list has several. */
    private String smtpAccountId;

    /** Makes the settings with their defaults. */
    public Mail() {}

    /**
     * Whether the JavaMailSender of the application sends through NewsMAN.
     *
     * @return true when it does
     */
    public boolean isEnabled() {
      return enabled;
    }

    /**
     * Sets whether the JavaMailSender of the application sends through NewsMAN.
     *
     * @param enabled true to send through NewsMAN
     */
    public void setEnabled(boolean enabled) {
      this.enabled = enabled;
    }

    /**
     * The SMTP account of the list to send through.
     *
     * @return the account id; null for the account of the list
     */
    public String getSmtpAccountId() {
      return smtpAccountId;
    }

    /**
     * Sets the SMTP account of the list to send through.
     *
     * @param smtpAccountId the ID shown with the SMTP settings in NewsMAN
     */
    public void setSmtpAccountId(String smtpAccountId) {
      this.smtpAccountId = smtpAccountId;
    }

    /** The settings. */
    @Override
    public String toString() {
      return "Mail{enabled: " + enabled + ", smtpAccountId: " + smtpAccountId + "}";
    }
  }

  /** The settings of the webhook endpoint. */
  public static final class Webhook {
    /** Whether the application answers the calls of NewsMAN's webhooks. It needs a secret. */
    private boolean enabled;

    /** The path of the webhook endpoint. */
    private String path = "/newsman/webhook";

    /**
     * A long random text. The webhook URL registered in NewsMAN carries it as the query
     * parameter "secret"; a call without it is refused.
     */
    private String secret;

    /** The largest request body the endpoint reads, in bytes. */
    private long maxBytes = 5000000;

    /** Makes the settings with their defaults. */
    public Webhook() {}

    /**
     * Whether the application answers the calls of NewsMAN's webhooks.
     *
     * @return true when it does
     */
    public boolean isEnabled() {
      return enabled;
    }

    /**
     * Sets whether the application answers the calls of NewsMAN's webhooks.
     *
     * @param enabled true to answer them
     */
    public void setEnabled(boolean enabled) {
      this.enabled = enabled;
    }

    /**
     * The path of the webhook endpoint.
     *
     * @return the path
     */
    public String getPath() {
      return path;
    }

    /**
     * Sets the path of the webhook endpoint.
     *
     * @param path the path, starting with a slash
     */
    public void setPath(String path) {
      this.path = path;
    }

    /**
     * The secret the webhook URL carries.
     *
     * @return the secret; null when it is not set
     */
    public String getSecret() {
      return secret;
    }

    /**
     * Sets the secret the webhook URL carries.
     *
     * @param secret a long random text
     */
    public void setSecret(String secret) {
      this.secret = secret;
    }

    /**
     * The largest request body the endpoint reads.
     *
     * @return the limit in bytes
     */
    public long getMaxBytes() {
      return maxBytes;
    }

    /**
     * Sets the largest request body the endpoint reads.
     *
     * @param maxBytes the limit in bytes; 0 or less for 5 MB
     */
    public void setMaxBytes(long maxBytes) {
      this.maxBytes = maxBytes;
    }

    /** The settings without the secret. */
    @Override
    public String toString() {
      return "Webhook{enabled: "
          + enabled
          + ", path: "
          + path
          + ", secret: "
          + masked(secret)
          + ", maxBytes: "
          + maxBytes
          + "}";
    }
  }

  /** The settings of the tracking script (NewsMAN Remarketing). */
  public static final class Tracking {
    /**
     * The remarketing id of the list, "site-list-form-hash", from the NewsMAN account (Settings,
     * Remarketing).
     */
    private String remarketingId;

    /** The first part of the remarketing id, when the four parts are set one by one. */
    private String siteId;

    /**
     * The second part of the remarketing id, when the four parts are set one by one; left out,
     * newsman.list-id is used.
     */
    private String listId;

    /** The third part of the remarketing id, when the four parts are set one by one. */
    private String formId;

    /** The fourth part of the remarketing id, when the four parts are set one by one. */
    private String controlListHash;

    /** Another https address to load the tracking script from (a proxy of t.newsmanapp.com). */
    private String scriptHost;

    /** The currency of the prices on the pages, for example EUR. */
    private String currency;

    /** Makes the settings with their defaults. */
    public Tracking() {}

    /**
     * The remarketing id of the list.
     *
     * @return the id; null when it is not set
     */
    public String getRemarketingId() {
      return remarketingId;
    }

    /**
     * Sets the remarketing id of the list.
     *
     * @param remarketingId "site-list-form-hash"
     */
    public void setRemarketingId(String remarketingId) {
      this.remarketingId = remarketingId;
    }

    /**
     * The first part of the remarketing id.
     *
     * @return the site id; null when it is not set
     */
    public String getSiteId() {
      return siteId;
    }

    /**
     * Sets the first part of the remarketing id.
     *
     * @param siteId the site id
     */
    public void setSiteId(String siteId) {
      this.siteId = siteId;
    }

    /**
     * The second part of the remarketing id.
     *
     * @return the list id; null when it is not set
     */
    public String getListId() {
      return listId;
    }

    /**
     * Sets the second part of the remarketing id.
     *
     * @param listId the list id
     */
    public void setListId(String listId) {
      this.listId = listId;
    }

    /**
     * The third part of the remarketing id.
     *
     * @return the form id; null when it is not set
     */
    public String getFormId() {
      return formId;
    }

    /**
     * Sets the third part of the remarketing id.
     *
     * @param formId the form id
     */
    public void setFormId(String formId) {
      this.formId = formId;
    }

    /**
     * The fourth part of the remarketing id.
     *
     * @return the hash; null when it is not set
     */
    public String getControlListHash() {
      return controlListHash;
    }

    /**
     * Sets the fourth part of the remarketing id.
     *
     * @param controlListHash the hash
     */
    public void setControlListHash(String controlListHash) {
      this.controlListHash = controlListHash;
    }

    /**
     * The address the tracking script is loaded from.
     *
     * @return the address; null for NewsMAN's own
     */
    public String getScriptHost() {
      return scriptHost;
    }

    /**
     * Sets the address the tracking script is loaded from.
     *
     * @param scriptHost an https URL without a query string
     */
    public void setScriptHost(String scriptHost) {
      this.scriptHost = scriptHost;
    }

    /**
     * The currency of the prices on the pages.
     *
     * @return the currency code; null for none
     */
    public String getCurrency() {
      return currency;
    }

    /**
     * Sets the currency of the prices on the pages.
     *
     * @param currency the currency code, for example "EUR"
     */
    public void setCurrency(String currency) {
      this.currency = currency;
    }

    /** The settings. */
    @Override
    public String toString() {
      return "Tracking{remarketingId: "
          + remarketingId
          + ", siteId: "
          + siteId
          + ", listId: "
          + listId
          + ", formId: "
          + formId
          + ", controlListHash: "
          + controlListHash
          + ", scriptHost: "
          + scriptHost
          + ", currency: "
          + currency
          + "}";
    }
  }

  /** The settings of the rate limiter of the client. */
  public static final class RateLimiter {
    private final Redis redis = new Redis();

    /** Makes the settings with their defaults. */
    public RateLimiter() {}

    /**
     * The settings of the rate limiter shared through Redis, {@code newsman.rate-limiter.redis.*}.
     *
     * @return the settings
     */
    public Redis getRedis() {
      return redis;
    }

    /** The settings. */
    @Override
    public String toString() {
      return "RateLimiter{redis: " + redis + "}";
    }
  }

  /** The settings of the rate limiter shared through Redis. */
  public static final class Redis {
    /**
     * Whether the API calls of every instance of the application are paced together, through
     * the Redis of the application.
     */
    private boolean enabled;

    /**
     * The part of every NewsMAN limit this application may use, above 0 and up to 1. Give each
     * application its part when several share the account.
     */
    private double share = 1.0;

    /** The longest wait before one call; a call that would wait longer fails. */
    private Duration maxWait = Duration.ofMinutes(2);

    /**
     * Put before every Redis key. Give each NewsMAN account its own when several accounts share
     * one Redis.
     */
    private String keyPrefix = "newsman:rate:";

    /** Makes the settings with their defaults. */
    public Redis() {}

    /**
     * Whether the API calls are paced through Redis.
     *
     * @return true when they are
     */
    public boolean isEnabled() {
      return enabled;
    }

    /**
     * Sets whether the API calls are paced through Redis.
     *
     * @param enabled true to pace them through Redis
     */
    public void setEnabled(boolean enabled) {
      this.enabled = enabled;
    }

    /**
     * The part of every NewsMAN limit this application may use.
     *
     * @return the share
     */
    public double getShare() {
      return share;
    }

    /**
     * Sets the part of every NewsMAN limit this application may use.
     *
     * @param share above 0 and up to 1
     */
    public void setShare(double share) {
      this.share = share;
    }

    /**
     * The longest wait before one call.
     *
     * @return the wait
     */
    public Duration getMaxWait() {
      return maxWait;
    }

    /**
     * Sets the longest wait before one call.
     *
     * @param maxWait zero or more
     */
    public void setMaxWait(Duration maxWait) {
      this.maxWait = maxWait;
    }

    /**
     * What is put before every Redis key.
     *
     * @return the prefix
     */
    public String getKeyPrefix() {
      return keyPrefix;
    }

    /**
     * Sets what is put before every Redis key.
     *
     * @param keyPrefix the prefix, not empty
     */
    public void setKeyPrefix(String keyPrefix) {
      this.keyPrefix = keyPrefix;
    }

    /** The settings. */
    @Override
    public String toString() {
      return "Redis{enabled: "
          + enabled
          + ", share: "
          + share
          + ", maxWait: "
          + maxWait
          + ", keyPrefix: "
          + keyPrefix
          + "}";
    }
  }

  /** The settings of the health indicator. */
  public static final class Health {
    /**
     * How long the health indicator keeps an answer of NewsMAN before it asks again, so that
     * health probes do not use up the rate limit of the account.
     */
    private Duration cache = Duration.ofSeconds(60);

    /** Makes the settings with their defaults. */
    public Health() {}

    /**
     * How long the health indicator keeps an answer of NewsMAN.
     *
     * @return the time
     */
    public Duration getCache() {
      return cache;
    }

    /**
     * Sets how long the health indicator keeps an answer of NewsMAN.
     *
     * @param cache the time; zero to ask at every probe
     */
    public void setCache(Duration cache) {
      this.cache = cache;
    }

    /** The settings. */
    @Override
    public String toString() {
      return "Health{cache: " + cache + "}";
    }
  }
}
