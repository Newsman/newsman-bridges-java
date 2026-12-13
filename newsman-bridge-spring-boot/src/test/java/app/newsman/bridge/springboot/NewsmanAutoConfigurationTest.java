package app.newsman.bridge.springboot;

import static org.assertj.core.api.Assertions.assertThat;

import app.newsman.bridge.springboot.test.NewsmanMockConfiguration;
import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.RateLimiter;
import app.newsman.sdk.Transport;
import app.newsman.sdk.TransportException;
import app.newsman.sdk.commerce.OrderSync;
import app.newsman.sdk.data.CsvDownload;
import app.newsman.sdk.data.SubscriberImporter;
import app.newsman.sdk.message.TransactionalMailer;
import app.newsman.sdk.testing.MockApi;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.SystemEnvironmentPropertySource;

class NewsmanAutoConfigurationTest {
  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withConfiguration(
              AutoConfigurations.of(
                  NewsmanAutoConfiguration.class,
                  NewsmanServicesAutoConfiguration.class,
                  NewsmanMailAutoConfiguration.class,
                  NewsmanWebhookAutoConfiguration.class,
                  NewsmanHealthAutoConfiguration.class));

  @Test
  void withoutAKeyNothingIsMadeAndNothingFails() {
    runner.run(
        context -> {
          assertThat(context).hasNotFailed();
          assertThat(context).doesNotHaveBean(NewsmanClient.class);
          assertThat(context).doesNotHaveBean(TransactionalMailer.class);
          assertThat(context).doesNotHaveBean(NewsmanSubscribers.class);
          assertThat(context).doesNotHaveBean(SubscriberImporter.class);
          assertThat(context).doesNotHaveBean(OrderSync.class);
          assertThat(context).doesNotHaveBean(CsvDownload.class);
          assertThat(context).doesNotHaveBean(NewsmanMailSender.class);
          assertThat(context).doesNotHaveBean(NewsmanWebhookEndpoint.class);
          assertThat(context).doesNotHaveBean("newsmanHealthIndicator");
          assertThat(context).doesNotHaveBean(RateLimiter.class);
        });
  }

  @Test
  void anEmptyKeyCountsAsNoKey() {
    runner
        .withPropertyValues(
            "newsman.api-key=", "newsman.list-id=12345", "newsman.mail.enabled=true")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).doesNotHaveBean(NewsmanClient.class);
              assertThat(context).doesNotHaveBean(NewsmanMailSender.class);
            });
  }

  @Test
  void theKeyIsReadFromTheEnvironmentVariable() {
    runner
        .withInitializer(
            context ->
                context
                    .getEnvironment()
                    .getPropertySources()
                    .addFirst(
                        new SystemEnvironmentPropertySource(
                            "systemEnvironment",
                            Map.of("NEWSMAN_API_KEY", "31-abc123", "NEWSMAN_LIST_ID", "12345"))))
        .run(
            context -> {
              assertThat(context.getBean(NewsmanClient.class).userId()).isEqualTo("31");
              assertThat(context.getBean(NewsmanSubscribers.class).listId()).isEqualTo(12345L);
            });
  }

  @Test
  void aKeyMakesTheClientAndTheServicesThatNeedNoList() {
    runner
        .withPropertyValues("newsman.api-key=1-abc123")
        .run(
            context -> {
              assertThat(context).hasSingleBean(NewsmanClient.class);
              assertThat(context.getBean(NewsmanClient.class).userId()).isEqualTo("1");
              assertThat(context).hasSingleBean(SubscriberImporter.class);
              assertThat(context).hasSingleBean(OrderSync.class);
              assertThat(context).hasSingleBean(CsvDownload.class);
              assertThat(context).doesNotHaveBean(TransactionalMailer.class);
              assertThat(context).doesNotHaveBean(NewsmanSubscribers.class);
            });
  }

  @Test
  void aListMakesTheMailerAndTheSubscriberHelper() {
    runner
        .withPropertyValues(
            "newsman.api-key=1-abc123",
            "newsman.list-id=12345",
            "newsman.mail.smtp-account-id=smtp-2")
        .run(
            context -> {
              TransactionalMailer mailer = context.getBean(TransactionalMailer.class);
              assertThat(mailer.listId()).isEqualTo(12345L);
              assertThat(mailer.accountId()).isEqualTo("smtp-2");
              assertThat(context.getBean(NewsmanSubscribers.class).listId()).isEqualTo(12345L);
            });
  }

  @Test
  void theUserIdAndTheKeyCanBeSetApart() {
    runner
        .withUserConfiguration(MockTransport.class)
        .withPropertyValues("newsman.user-id=42", "newsman.api-key=abc123")
        .run(
            context -> {
              MockApi api = context.getBean(MockApi.class).reply(List.of());
              context.getBean(NewsmanClient.class).list().all();
              assertThat(api.lastRequest().header("Authorization")).contains("42-abc123");
            });
  }

  @Test
  void theSettingsReachTheClient() {
    runner
        .withUserConfiguration(MockTransport.class)
        .withPropertyValues(
            "newsman.api-key=1-abc123",
            "newsman.endpoint=https://api.example.org/v2/",
            "newsman.timeout=7s",
            "newsman.max-retries=0",
            "newsman.retry-delay=10ms")
        .run(
            context -> {
              MockApi api = context.getBean(MockApi.class).fail();
              NewsmanClient client = context.getBean(NewsmanClient.class);
              assertThat(client.endpoint()).isEqualTo("https://api.example.org/v2/");
              assertThat(client.timeout()).isEqualTo(Duration.ofSeconds(7));
              // With no retry, the one failure queued is what the caller gets.
              org.assertj.core.api.Assertions.assertThatThrownBy(() -> client.list().all())
                  .isInstanceOf(TransportException.class);
              assertThat(api.requests()).hasSize(1);
              assertThat(api.lastRequest().timeout()).isEqualTo(Duration.ofSeconds(7));
              assertThat(api.lastRequest().header("User-Agent"))
                  .endsWith(" newsman-bridge-spring-boot/" + BridgeVersion.VERSION);
            });
  }

  @Test
  void theUserAgentSuffixCanBeChanged() {
    runner
        .withUserConfiguration(MockTransport.class)
        .withPropertyValues("newsman.api-key=1-abc123", "newsman.user-agent-suffix=my-shop/2.1")
        .run(
            context -> {
              MockApi api = context.getBean(MockApi.class).reply(List.of());
              context.getBean(NewsmanClient.class).list().all();
              assertThat(api.lastRequest().header("User-Agent")).endsWith(" my-shop/2.1");
            });
  }

  @Test
  void aWrongKeyStopsTheApplicationWithoutShowingTheKey() {
    runner
        .withPropertyValues("newsman.api-key=wrong key 0123456789abcdef")
        .run(
            context -> {
              assertThat(context).hasFailed();
              Throwable failure = context.getStartupFailure();
              StringBuilder text = new StringBuilder();
              for (Throwable t = failure; t != null; t = t.getCause()) {
                text.append(t).append('\n');
              }
              assertThat(text.toString()).contains("<user_id>-<api_key>");
              assertThat(text.toString()).doesNotContain("0123456789abcdef");
            });
  }

  @Test
  void aTransportBeanOfTheApplicationMakesTheCalls() {
    runner
        .withUserConfiguration(MockTransport.class)
        .withPropertyValues("newsman.api-key=1-abc123")
        .run(
            context -> {
              MockApi api = context.getBean(MockApi.class).reply(List.of());
              context.getBean(NewsmanClient.class).list().all();
              assertThat(api.lastRequest().operation()).isEqualTo("list.all");
            });
  }

  @Test
  void theCustomizersAreAppliedInTheirOrder() {
    runner
        .withUserConfiguration(MockTransport.class, Customizers.class)
        .withPropertyValues("newsman.api-key=1-abc123", "newsman.user-agent-suffix=from-settings")
        .run(
            context -> {
              MockApi api = context.getBean(MockApi.class).reply(List.of());
              context.getBean(NewsmanClient.class).list().all();
              // The second customizer has the last word; the settings come before both.
              assertThat(api.lastRequest().header("User-Agent")).endsWith(" second/1");
              assertThat(context.getBean(Customizers.class).seen)
                  .containsExactly("first", "second");
            });
  }

  @Test
  void aRateLimiterBeanOfTheApplicationPacesTheCalls() {
    runner
        .withUserConfiguration(MockTransport.class, CountingLimiter.class)
        .withPropertyValues("newsman.api-key=1-abc123")
        .run(
            context -> {
              context.getBean(MockApi.class).reply(List.of()).reply(List.of());
              NewsmanClient client = context.getBean(NewsmanClient.class);
              client.list().all();
              client.list().all();
              assertThat(context.getBean(CountingLimiter.class).operations)
                  .containsExactly("list.all", "list.all");
            });
  }

  @Test
  void theBeansOfTheApplicationWin() {
    runner
        .withUserConfiguration(OwnBeans.class)
        .withPropertyValues("newsman.api-key=1-abc123", "newsman.list-id=12345")
        .run(
            context -> {
              assertThat(context).hasSingleBean(NewsmanClient.class);
              assertThat(context.getBean(NewsmanClient.class).userId()).isEqualTo("99");
              assertThat(context).hasSingleBean(TransactionalMailer.class);
              assertThat(context.getBean(TransactionalMailer.class).listId()).isEqualTo(777L);
              assertThat(context).hasSingleBean(OrderSync.class);
              assertThat(context.getBean(OrderSync.class).ordersPerCall()).isEqualTo(50);
              assertThat(context).hasSingleBean(SubscriberImporter.class);
              assertThat(context.getBean(SubscriberImporter.class))
                  .isSameAs(context.getBean(OwnBeans.class).importer);
              assertThat(context).hasSingleBean(NewsmanSubscribers.class);
              assertThat(context.getBean(NewsmanSubscribers.class).listId()).isEqualTo(888L);
              assertThat(context).hasSingleBean(CsvDownload.class);
              assertThat(context.getBean(CsvDownload.class).timeout())
                  .isEqualTo(Duration.ofSeconds(3));
              assertThat(context).hasSingleBean(NewsmanTracking.class);
              assertThat(context.getBean(NewsmanTracking.class).remarketingId())
                  .isEqualTo("1-2-3-own");
            });
  }

  @Test
  void aClientBeanOfTheApplicationGetsTheServicesWithoutAKeyInTheSettings() {
    runner
        .withUserConfiguration(OwnClient.class)
        .withPropertyValues("newsman.list-id=12345")
        .run(
            context -> {
              assertThat(context).hasSingleBean(NewsmanClient.class);
              assertThat(context).hasSingleBean(OrderSync.class);
              assertThat(context).hasSingleBean(TransactionalMailer.class);
              assertThat(context).hasSingleBean(NewsmanSubscribers.class);
            });
  }

  @Test
  void theMockConfigurationPutsTheFakeApiInPlaceAndNeedsNoKey() {
    runner
        .withUserConfiguration(NewsmanMockConfiguration.class)
        .withPropertyValues("newsman.list-id=12345", "newsman.max-retries=2")
        .run(
            context -> {
              MockApi api = context.getBean(MockApi.class);
              NewsmanClient client = context.getBean(NewsmanClient.class);
              assertThat(client.userId()).isEqualTo("1");

              api.reply("4321");
              context.getBean(NewsmanSubscribers.class).subscribe("ana@example.org", "203.0.113.7");
              assertThat(api.lastRequest().operation()).isEqualTo("subscriber.saveSubscribe");
              assertThat(api.lastRequest().param("email")).isEqualTo("ana@example.org");
              assertThat(api.lastRequest().header("Authorization")).contains(MockApi.TOKEN);

              // A read is tried again after a network failure, without waiting in a test.
              api.fail().fail().reply(List.of());
              long start = System.nanoTime();
              client.list().all();
              assertThat(Duration.ofNanos(System.nanoTime() - start))
                  .isLessThan(Duration.ofMillis(400));
              assertThat(api.requests()).hasSize(4);
            });
  }

  @Test
  void theMockConfigurationKeepsTheKeyOfTheSettingsWhenThereIsOne() {
    runner
        .withUserConfiguration(NewsmanMockConfiguration.class)
        .withPropertyValues("newsman.api-key=55-abc123")
        .run(context -> assertThat(context.getBean(NewsmanClient.class).userId()).isEqualTo("55"));
  }

  @Configuration(proxyBeanMethods = false)
  static class MockTransport {
    @Bean
    MockApi mockApi() {
      return new MockApi();
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class Customizers {
    final List<String> seen = new ArrayList<>();

    @Bean
    @Order(2)
    NewsmanClientCustomizer second() {
      return builder -> {
        seen.add("second");
        builder.userAgentSuffix("second/1");
      };
    }

    @Bean
    @Order(1)
    NewsmanClientCustomizer first() {
      return builder -> {
        seen.add("first");
        builder.userAgentSuffix("first/1");
      };
    }
  }

  static class CountingLimiter implements RateLimiter {
    final List<String> operations = new ArrayList<>();

    @Override
    public void acquire(String operation) {
      operations.add(operation);
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class OwnClient {
    @Bean
    NewsmanClient ownClient() {
      return new MockApi().clientBuilder().build();
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class OwnBeans {
    SubscriberImporter importer;

    @Bean
    NewsmanClient ownClient() {
      Transport transport = new MockApi();
      return NewsmanClient.builder("99-own").transport(transport).build();
    }

    @Bean
    TransactionalMailer ownMailer(NewsmanClient client) {
      return TransactionalMailer.of(client, 777);
    }

    @Bean
    OrderSync ownOrderSync(NewsmanClient client) {
      return OrderSync.of(client, 50);
    }

    @Bean
    SubscriberImporter ownImporter(NewsmanClient client) {
      importer = SubscriberImporter.of(client);
      return importer;
    }

    @Bean
    NewsmanSubscribers ownSubscribers(NewsmanClient client) {
      return new NewsmanSubscribers(client, 888);
    }

    @Bean
    CsvDownload ownDownload() {
      return CsvDownload.builder().timeout(Duration.ofSeconds(3)).build();
    }

    @Bean
    NewsmanTracking ownTracking() {
      NewsmanProperties properties = new NewsmanProperties();
      properties.getTracking().setRemarketingId("1-2-3-own");
      return new NewsmanTracking(properties);
    }
  }
}
