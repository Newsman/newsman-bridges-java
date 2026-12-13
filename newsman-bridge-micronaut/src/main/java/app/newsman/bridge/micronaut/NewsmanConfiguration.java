package app.newsman.bridge.micronaut;

import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.NewsmanClient;
import io.micronaut.context.annotation.ConfigurationProperties;
import java.time.Duration;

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
@ConfigurationProperties(NewsmanConfiguration.PREFIX)
public final class NewsmanConfiguration {
  /** The prefix of the settings. */
  public static final String PREFIX = "newsman";

  /** A setting that holds text: what {@code @Requires(pattern = ...)} checks. */
  static final String HAS_TEXT = "(?s).*\\S.*";

  private String apiKey;
  private String userId;
  private Long listId;
  private String endpoint = NewsmanClient.DEFAULT_ENDPOINT;
  private Duration timeout = NewsmanClient.DEFAULT_TIMEOUT;
  private int maxRetries = NewsmanClient.DEFAULT_MAX_RETRIES;
  private Duration retryDelay = NewsmanClient.DEFAULT_RETRY_DELAY;
  private boolean waitOnRateLimit;
  private String userAgentSuffix = BridgeVersion.USER_AGENT;
  private Mail mail = new Mail();
  private Webhook webhook = new Webhook();
  private Tracking tracking = new Tracking();
  private Health health = new Health();

  /** Makes the settings with their defaults. */
  public NewsmanConfiguration() {}

  /**
   * The API key, with the user id in front unless {@link #getUserId()} gives it.
   *
   * @return the key; null when it is not set
   */
  public String getApiKey() {
    return apiKey;
  }

  /**
   * The API key of the NewsMAN account (Settings, API), written with the user id in front:
   * "&lt;user id&gt;-&lt;api key&gt;". The key alone when newsman.user-id is set. Without a key
   * the bridge makes no client.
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
   * The numeric user id of the NewsMAN account, when newsman.api-key holds the key alone.
   *
   * @param userId the numeric user id
   */
  public void setUserId(String userId) {
    this.userId = userId;
  }

  /**
   * The list the mail sender uses.
   *
   * @return the list id; null when it is not set
   */
  public Long getListId() {
    return listId;
  }

  /**
   * The list the mail sender uses: NewsMAN identifies the SMTP account from it.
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
   * The address of the NewsMAN API. Default https://api.newsman.app/v2/.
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
   * How long one API call may take. Default 30s.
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
   * How many times a failed call that is safe to repeat is tried again; 0 for never. Default 2.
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
   * The wait before the first retry; it doubles for each next one. Default 500ms.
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
   * Whether a call that hit the rate limit of the account waits 61 seconds and is tried once
   * more. Default false.
   *
   * @param waitOnRateLimit true to wait and try once more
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
   * Text added to the User-Agent header of the API calls. Default newsman-bridge-micronaut and
   * its version.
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
   * Sets the settings of the mail sender.
   *
   * @param mail the settings
   */
  public void setMail(Mail mail) {
    this.mail = mail;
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
   * Sets the settings of the webhook endpoint.
   *
   * @param webhook the settings
   */
  public void setWebhook(Webhook webhook) {
    this.webhook = webhook;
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
   * Sets the settings of the tracking script.
   *
   * @param tracking the settings
   */
  public void setTracking(Tracking tracking) {
    this.tracking = tracking;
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
   * Sets the settings of the health indicator.
   *
   * @param health the settings
   */
  public void setHealth(Health health) {
    this.health = health;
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
   * NewsmanClient slow = configuration.clientBuilder().timeout(Duration.ofMinutes(2)).build();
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
    NewsmanClient.Builder builder = NewsmanClient.builder(token());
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
    return "NewsmanConfiguration{apiKey: "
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

  /** The settings of the mail sender, {@code newsman.mail.*}. */
  @ConfigurationProperties("mail")
  public static final class Mail {
    private boolean enabled;
    private String smtpAccountId;

    /** Makes the settings with their defaults. */
    public Mail() {}

    /**
     * Whether Micronaut Email sends through NewsMAN.
     *
     * @return true when it does
     */
    public boolean isEnabled() {
      return enabled;
    }

    /**
     * Whether Micronaut Email sends through NewsMAN: the bridge then adds the sender named
     * "newsman". It needs newsman.api-key and newsman.list-id. Default false.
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
     * The SMTP account of the list to send through, when the list has several (the ID shown
     * with the SMTP settings in NewsMAN).
     *
     * @param smtpAccountId the account id
     */
    public void setSmtpAccountId(String smtpAccountId) {
      this.smtpAccountId = smtpAccountId;
    }

    /** The settings. */
    @Override
    public String toString() {
      return "{enabled: " + enabled + ", smtpAccountId: " + smtpAccountId + "}";
    }
  }

  /** The settings of the webhook endpoint, {@code newsman.webhook.*}. */
  @ConfigurationProperties("webhook")
  public static final class Webhook {
    /** The path of the webhook endpoint, unless another one is set. */
    public static final String DEFAULT_PATH = "/newsman/webhook";

    private boolean enabled;
    private String path = DEFAULT_PATH;
    private String secret;
    private long maxBytes = app.newsman.sdk.webhook.Webhook.DEFAULT_MAX_BYTES;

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
     * Whether the application answers the calls of NewsMAN's webhooks. It needs
     * newsman.webhook.secret. Default false.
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
     * The path of the webhook endpoint. Default /newsman/webhook.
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
     * A long random text. The webhook URL registered in NewsMAN carries it as the query
     * parameter "secret"; a call without it is refused.
     *
     * @param secret the secret
     */
    public void setSecret(String secret) {
      this.secret = secret;
    }

    /**
     * The largest request body the endpoint takes.
     *
     * @return the limit in bytes
     */
    public long getMaxBytes() {
      return maxBytes;
    }

    /**
     * The largest request body the endpoint takes, in bytes. Default 5000000.
     *
     * @param maxBytes the limit in bytes; 0 or less for the default
     */
    public void setMaxBytes(long maxBytes) {
      this.maxBytes = maxBytes;
    }

    /** The settings without the secret. */
    @Override
    public String toString() {
      return "{enabled: "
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

  /** The settings of the tracking script (NewsMAN Remarketing), {@code newsman.tracking.*}. */
  @ConfigurationProperties("tracking")
  public static final class Tracking {
    private String remarketingId;
    private String siteId;
    private String listId;
    private String formId;
    private String controlListHash;
    private String scriptHost;
    private String currency;

    /** Makes the settings with their defaults. */
    public Tracking() {}

    /**
     * The remarketing id of the list.
     *
     * @return the remarketing id; null when it is not set
     */
    public String getRemarketingId() {
      return remarketingId;
    }

    /**
     * The remarketing id of the list, "site-list-form-hash", from the NewsMAN account (Settings,
     * Remarketing).
     *
     * @param remarketingId the remarketing id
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
     * The first part of the remarketing id, when the four parts are set one by one.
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
     * The second part of the remarketing id, when the four parts are set one by one; left out,
     * newsman.list-id is used.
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
     * The third part of the remarketing id, when the four parts are set one by one.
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
     * The fourth part of the remarketing id, when the four parts are set one by one.
     *
     * @param controlListHash the hash
     */
    public void setControlListHash(String controlListHash) {
      this.controlListHash = controlListHash;
    }

    /**
     * The address the tracking script is loaded from.
     *
     * @return the address; null for the one of NewsMAN
     */
    public String getScriptHost() {
      return scriptHost;
    }

    /**
     * Another https address to load the tracking script from (a proxy of t.newsmanapp.com).
     *
     * @param scriptHost an https URL
     */
    public void setScriptHost(String scriptHost) {
      this.scriptHost = scriptHost;
    }

    /**
     * The currency of the prices on the pages.
     *
     * @return the currency code; null when it is not set
     */
    public String getCurrency() {
      return currency;
    }

    /**
     * The currency of the prices on the pages, for example EUR.
     *
     * @param currency the currency code
     */
    public void setCurrency(String currency) {
      this.currency = currency;
    }

    /** The settings. */
    @Override
    public String toString() {
      return "{remarketingId: "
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

  /** The settings of the health indicator, {@code newsman.health.*}. */
  @ConfigurationProperties("health")
  public static final class Health {
    private boolean enabled = true;
    private Duration cache = Duration.ofSeconds(60);

    /** Makes the settings with their defaults. */
    public Health() {}

    /**
     * Whether the health endpoint of the application also reports NewsMAN.
     *
     * @return true when it does
     */
    public boolean isEnabled() {
      return enabled;
    }

    /**
     * Whether the health endpoint of the application also reports NewsMAN, when Micronaut
     * Management is present. Default true.
     *
     * @param enabled false to leave NewsMAN out
     */
    public void setEnabled(boolean enabled) {
      this.enabled = enabled;
    }

    /**
     * How long the health indicator keeps an answer of NewsMAN.
     *
     * @return the time
     */
    public Duration getCache() {
      return cache;
    }

    /**
     * How long the health indicator keeps an answer of NewsMAN before it asks again, so that
     * health probes do not use up the rate limit of the account. Default 60s.
     *
     * @param cache the time; zero to ask every time
     */
    public void setCache(Duration cache) {
      this.cache = cache;
    }

    /** The settings. */
    @Override
    public String toString() {
      return "{enabled: " + enabled + ", cache: " + cache + "}";
    }
  }
}
