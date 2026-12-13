package app.newsman.bridge.micronaut;

import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.RateLimiter;
import app.newsman.sdk.Transport;
import app.newsman.sdk.commerce.OrderSync;
import app.newsman.sdk.data.SubscriberImporter;
import app.newsman.sdk.message.TransactionalMailer;
import app.newsman.sdk.testing.MockApi;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;

/**
 * Makes the beans of the bridge from the settings {@code newsman.*}: the client of the NewsMAN
 * API, the mailer, the importer of subscribers, the order sync and the tracking script helper.
 *
 * <p>A bean of the same type in the application takes the place of the one made here: declare
 * yours and the bridge makes none ({@code @Replaces} works too).
 */
@Factory
public final class NewsmanFactory {
  /** Makes the factory. */
  public NewsmanFactory() {}

  /**
   * The client of the NewsMAN API, when {@code newsman.api-key} is set. A {@link Transport}
   * bean, when the application or a test has one, makes the HTTP calls and a {@link RateLimiter}
   * bean paces them; every {@link NewsmanClientCustomizer} bean may change the client before it
   * is built.
   *
   * @param configuration the settings of the bridge
   * @param transport the transport bean, when there is one
   * @param rateLimiter the rate limiter bean, when there is one
   * @param customizers the customizer beans, in their order
   * @return the client
   * @throws app.newsman.sdk.InvalidArgumentException when a setting cannot be used; the message
   *     never holds the key
   */
  @Singleton
  @Requires(property = "newsman.api-key", pattern = NewsmanConfiguration.HAS_TEXT)
  @Requires(missingBeans = NewsmanClient.class)
  public NewsmanClient newsmanClient(
      NewsmanConfiguration configuration,
      Optional<Transport> transport,
      Optional<RateLimiter> rateLimiter,
      List<NewsmanClientCustomizer> customizers) {
    NewsmanClient.Builder builder = configuration.clientBuilder();
    if (transport.isPresent()) {
      builder.transport(transport.get());
      if (transport.get() instanceof MockApi) {
        // Tests do not wait between two tries.
        builder.sleeper(duration -> {});
      }
    }
    if (rateLimiter.isPresent()) {
      builder.rateLimiter(rateLimiter.get());
    }
    for (NewsmanClientCustomizer customizer : customizers) {
      customizer.customize(builder);
    }
    return builder.build();
  }

  /**
   * The mailer that sends transactional emails through the list {@code newsman.list-id} (and
   * the SMTP account {@code newsman.mail.smtp-account-id}, when set).
   *
   * @param client the client
   * @param configuration the settings of the bridge
   * @return the mailer
   */
  @Singleton
  @Requires(beans = NewsmanClient.class)
  @Requires(property = "newsman.list-id", pattern = NewsmanConfiguration.HAS_TEXT)
  @Requires(missingBeans = TransactionalMailer.class)
  public TransactionalMailer newsmanTransactionalMailer(
      NewsmanClient client, NewsmanConfiguration configuration) {
    TransactionalMailer mailer = TransactionalMailer.of(client, configuration.getListId());
    String account = NewsmanConfiguration.text(configuration.getMail().getSmtpAccountId());
    return account.isEmpty() ? mailer : mailer.withSmtpAccount(account);
  }

  /**
   * The importer of subscribers (many rows, cut into calls NewsMAN takes).
   *
   * @param client the client
   * @return the importer
   */
  @Singleton
  @Requires(beans = NewsmanClient.class)
  @Requires(missingBeans = SubscriberImporter.class)
  public SubscriberImporter newsmanSubscriberImporter(NewsmanClient client) {
    return SubscriberImporter.of(client);
  }

  /**
   * The order sync: saves the orders of a shop into NewsMAN.
   *
   * @param client the client
   * @return the order sync
   */
  @Singleton
  @Requires(beans = NewsmanClient.class)
  @Requires(missingBeans = OrderSync.class)
  public OrderSync newsmanOrderSync(NewsmanClient client) {
    return OrderSync.of(client);
  }

  /**
   * The helper that makes the tracking script of a page from {@code newsman.tracking.*}. It
   * needs no API key.
   *
   * @param configuration the settings of the bridge
   * @return the helper
   * @throws app.newsman.sdk.InvalidArgumentException when the remarketing id or the script host
   *     is set and cannot be used
   */
  @Singleton
  @Requires(missingBeans = NewsmanTracking.class)
  public NewsmanTracking newsmanTracking(NewsmanConfiguration configuration) {
    return new NewsmanTracking(configuration);
  }
}
