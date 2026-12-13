package app.newsman.bridge.quarkus;

import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.Transport;
import app.newsman.sdk.commerce.OrderSync;
import app.newsman.sdk.data.SubscriberImporter;
import app.newsman.sdk.message.TransactionalMailer;
import app.newsman.sdk.testing.MockApi;
import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

/**
 * Makes the beans of the bridge from the settings {@code quarkus.newsman.*}: the {@link
 * NewsmanClient}, the {@link TransactionalMailer}, the {@link SubscriberImporter}, the {@link
 * OrderSync} and the {@link NewsmanTracking}. A bean of the same type in the application takes
 * the place of the bridge's.
 *
 * <p>Each bean is made at its first injection, so an application that has no API key starts as
 * long as nothing injects the client.
 */
// Quarkus 4 prefers CDI's @Reserve, which Quarkus 3 does not have; @DefaultBean works on both.
@SuppressWarnings("removal")
@Singleton
public final class NewsmanProducers {
  /** Makes the producer; Quarkus calls it. */
  public NewsmanProducers() {}

  /**
   * The client of the application. A {@link Transport} bean of the application makes the calls
   * in place of the JDK's HTTP client; every {@link NewsmanClientCustomizer} bean is applied to
   * the builder.
   *
   * @param config the settings of the bridge
   * @param transport the application's own transport, when it has one
   * @param customizers what the application changes on the builder
   * @return the client
   * @throws NewsmanNotConfiguredException when no API key is set; the message never holds the key
   */
  @Produces
  @Singleton
  @DefaultBean
  public NewsmanClient newsmanClient(
      NewsmanConfig config,
      Instance<Transport> transport,
      Instance<NewsmanClientCustomizer> customizers) {
    Transport given = transport.isResolvable() ? transport.get() : null;
    String token = token(config);
    if (token.isEmpty() && given instanceof MockApi) {
      // A test that put the mock in place needs no key of its own.
      token = MockApi.TOKEN;
    }
    if (token.isEmpty()) {
      throw new NewsmanNotConfiguredException(
          "NewsMAN is not configured: set quarkus.newsman.api-key to \"<user id>-<api key>\","
              + " from the NewsMAN account, Settings > API.");
    }
    NewsmanClient.Builder builder =
        NewsmanClient.builder(token)
            .endpoint(config.endpoint())
            .timeout(config.timeout())
            .maxRetries(config.maxRetries())
            .retryDelay(config.retryDelay())
            .waitOnRateLimit(config.waitOnRateLimit())
            .userAgentSuffix(config.userAgentSuffix());
    if (given != null) {
      builder.transport(given);
    }
    if (given instanceof MockApi) {
      // Tests do not wait between two tries.
      builder.sleeper(duration -> {});
    }
    for (NewsmanClientCustomizer customizer : customizers) {
      customizer.customize(builder);
    }
    return builder.build();
  }

  /**
   * The mailer of the SDK, for the list {@code quarkus.newsman.list-id}.
   *
   * @param client the client
   * @param config the settings of the bridge
   * @return the mailer
   * @throws NewsmanNotConfiguredException when no list is set
   */
  @Produces
  @Singleton
  @DefaultBean
  public TransactionalMailer newsmanTransactionalMailer(
      NewsmanClient client, NewsmanConfig config) {
    if (config.listId().isEmpty()) {
      throw new NewsmanNotConfiguredException(
          "The NewsMAN mailer needs quarkus.newsman.list-id: the list whose SMTP account sends"
              + " the email.");
    }
    return TransactionalMailer.of(client, config.listId().getAsLong())
        .withSmtpAccount(Texts.of(config.mail().smtpAccountId()));
  }

  /**
   * The importer of the SDK: many subscribers in few calls.
   *
   * @param client the client
   * @return the importer
   */
  @Produces
  @Singleton
  @DefaultBean
  public SubscriberImporter newsmanSubscriberImporter(NewsmanClient client) {
    return SubscriberImporter.of(client);
  }

  /**
   * The order sync of the SDK: orders for NewsMAN Remarketing.
   *
   * @param client the client
   * @return the order sync
   */
  @Produces
  @Singleton
  @DefaultBean
  public OrderSync newsmanOrderSync(NewsmanClient client) {
    return OrderSync.of(client);
  }

  /**
   * The maker of the tracking script.
   *
   * @param config the settings of the bridge
   * @return the maker of tracking scripts
   */
  @Produces
  @Singleton
  @DefaultBean
  public NewsmanTracking newsmanTracking(NewsmanConfig config) {
    return new NewsmanTracking(config);
  }

  /** The key as the SDK takes it: the user id, a dash, the key; empty when no key is set. */
  static String token(NewsmanConfig config) {
    String key = Texts.of(config.apiKey());
    String user = Texts.of(config.userId());
    // A key that already carries the user id is taken as it is.
    return key.isEmpty() || user.isEmpty() || key.indexOf('-') >= 0 ? key : user + "-" + key;
  }
}
