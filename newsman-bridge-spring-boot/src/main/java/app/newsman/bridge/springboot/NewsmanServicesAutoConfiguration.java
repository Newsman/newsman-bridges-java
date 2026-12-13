package app.newsman.bridge.springboot;

import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.commerce.OrderSync;
import app.newsman.sdk.data.CsvDownload;
import app.newsman.sdk.data.SubscriberImporter;
import app.newsman.sdk.message.TransactionalMailer;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;

/**
 * Makes the services of the SDK as beans, for an application that has a {@link NewsmanClient}:
 * {@link SubscriberImporter}, {@link OrderSync} and {@link CsvDownload}, and, when {@code
 * newsman.list-id} is set, {@link TransactionalMailer} and {@link NewsmanSubscribers}. A bean of
 * the same type in the application takes the place of the one made here.
 */
@AutoConfiguration(after = NewsmanAutoConfiguration.class)
@ConditionalOnBean(NewsmanClient.class)
public final class NewsmanServicesAutoConfiguration {
  /** Makes the configuration; Spring calls it. */
  public NewsmanServicesAutoConfiguration() {}

  @Bean
  @ConditionalOnMissingBean
  @Conditional(TextPropertyCondition.ListId.class)
  TransactionalMailer newsmanTransactionalMailer(
      NewsmanClient client, NewsmanProperties properties) {
    return TransactionalMailer.of(client, properties.getListId())
        .withSmtpAccount(NewsmanProperties.text(properties.getMail().getSmtpAccountId()));
  }

  @Bean
  @ConditionalOnMissingBean
  @Conditional(TextPropertyCondition.ListId.class)
  NewsmanSubscribers newsmanSubscribers(NewsmanClient client, NewsmanProperties properties) {
    return new NewsmanSubscribers(client, properties.getListId());
  }

  @Bean
  @ConditionalOnMissingBean
  SubscriberImporter newsmanSubscriberImporter(NewsmanClient client) {
    return SubscriberImporter.of(client);
  }

  @Bean
  @ConditionalOnMissingBean
  OrderSync newsmanOrderSync(NewsmanClient client) {
    return OrderSync.of(client);
  }

  // Lazy: it has an HTTP client of its own, made only for an application that downloads.
  @Bean
  @Lazy
  @ConditionalOnMissingBean
  CsvDownload newsmanCsvDownload() {
    return CsvDownload.create();
  }
}
