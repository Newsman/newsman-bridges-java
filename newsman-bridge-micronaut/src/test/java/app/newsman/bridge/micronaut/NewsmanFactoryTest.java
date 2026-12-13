package app.newsman.bridge.micronaut;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.RateLimiter;
import app.newsman.sdk.Transport;
import app.newsman.sdk.commerce.OrderSync;
import app.newsman.sdk.data.SubscriberImporter;
import app.newsman.sdk.message.TransactionalMailer;
import app.newsman.sdk.testing.MockApi;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Replaces;
import io.micronaut.context.annotation.Requires;
import io.micronaut.context.exceptions.BeanInstantiationException;
import io.micronaut.core.annotation.Order;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NewsmanFactoryTest {
  private static final List<String> APPLIED = new ArrayList<>();

  @Test
  void withoutAKeyThereIsNoClientAndNothingThatNeedsOne() {
    try (ApplicationContext context = Support.context("newsman.list-id", "12345")) {
      assertFalse(context.containsBean(NewsmanClient.class));
      assertFalse(context.containsBean(TransactionalMailer.class));
      assertFalse(context.containsBean(SubscriberImporter.class));
      assertFalse(context.containsBean(OrderSync.class));
      assertTrue(context.containsBean(NewsmanConfiguration.class));
      assertTrue(context.containsBean(NewsmanTracking.class));
    }
  }

  @Test
  void aBlankKeyIsNoKey() {
    try (ApplicationContext context = Support.context("newsman.api-key", "  ")) {
      assertFalse(context.containsBean(NewsmanClient.class));
      assertFalse(context.containsBean(SubscriberImporter.class));
    }
    try (ApplicationContext context = Support.context("newsman.api-key", "")) {
      assertFalse(context.containsBean(NewsmanClient.class));
    }
  }

  @Test
  void withAKeyThereIsAClientAnImporterAndAnOrderSync() {
    try (ApplicationContext context = Support.context("newsman.api-key", Support.KEY)) {
      NewsmanClient client = context.getBean(NewsmanClient.class);

      assertEquals("1", client.userId());
      assertEquals("https://api.newsman.app/v2/", client.endpoint());
      assertTrue(
          client.userAgent().endsWith("newsman-bridge-micronaut/1.0.0"), client.userAgent());
      assertSame(client, context.getBean(NewsmanClient.class));
      assertTrue(context.containsBean(SubscriberImporter.class));
      assertTrue(context.containsBean(OrderSync.class));
      // The mailer needs a list.
      assertFalse(context.containsBean(TransactionalMailer.class));
    }
  }

  @Test
  void theClientTakesTheSettings() {
    try (ApplicationContext context =
        Support.context(
            "newsman.api-key", "abcdef",
            "newsman.user-id", "7",
            "newsman.endpoint", "https://api.example.org/v2/",
            "newsman.timeout", "5s",
            "newsman.user-agent-suffix", "my-shop/2.1")) {
      NewsmanClient client = context.getBean(NewsmanClient.class);

      assertEquals("7", client.userId());
      assertEquals("https://api.example.org/v2/", client.endpoint());
      assertEquals(Duration.ofSeconds(5), client.timeout());
      assertTrue(client.userAgent().endsWith("my-shop/2.1"), client.userAgent());
    }
  }

  @Test
  void withAKeyAndAListThereIsAMailer() {
    try (ApplicationContext context =
        Support.context("newsman.api-key", Support.KEY, "newsman.list-id", "12345")) {
      TransactionalMailer mailer = context.getBean(TransactionalMailer.class);

      assertEquals(12345L, mailer.listId());
      assertEquals("", mailer.accountId());
    }
  }

  @Test
  void theMailerSendsThroughTheSmtpAccountOfTheSettings() {
    try (ApplicationContext context =
        Support.context(
            "newsman.api-key", Support.KEY,
            "newsman.list-id", "12345",
            "newsman.mail.smtp-account-id", "acc-9")) {
      assertEquals("acc-9", context.getBean(TransactionalMailer.class).accountId());
    }
  }

  @Test
  void aTransportBeanMakesTheCallsOfTheClient() {
    MockApi api = new MockApi();
    api.reply(List.of(Map.of("list_id", "12345", "list_name", "Main")));
    try (ApplicationContext context = Support.context(api, "newsman.api-key", Support.KEY)) {
      List<Object> lists = context.getBean(NewsmanClient.class).list().all().asList();

      assertEquals(1, lists.size());
      assertEquals("list.all", api.lastRequest().operation());
      assertTrue(
          api.lastRequest().header("User-Agent").endsWith("newsman-bridge-micronaut/1.0.0"));
    }
  }

  @Test
  void aRateLimiterBeanPacesTheCallsOfTheClient() {
    MockApi api = new MockApi().reply(List.of());
    List<String> paced = new ArrayList<>();
    ApplicationContext context =
        ApplicationContext.builder()
            .properties(Support.settings("newsman.api-key", Support.KEY))
            .build();
    context.registerSingleton(Transport.class, api);
    context.registerSingleton(RateLimiter.class, paced::add);
    try (context) {
      context.start().getBean(NewsmanClient.class).list().all();

      assertEquals(List.of("list.all"), paced);
    }
  }

  @Test
  void aFailedReadIsTriedAgainWithoutWaitingOnTheMock() {
    MockApi api = new MockApi();
    api.fail().fail().reply(List.of());
    try (ApplicationContext context = Support.context(api, "newsman.api-key", Support.KEY)) {
      context.getBean(NewsmanClient.class).list().all();

      assertEquals(3, api.requests().size());
    }
  }

  @Test
  void aWrongKeyStopsTheClientWithoutShowingTheKey() {
    try (ApplicationContext context = Support.context("newsman.api-key", "notatoken")) {
      BeanInstantiationException failure =
          assertThrows(
              BeanInstantiationException.class, () -> context.getBean(NewsmanClient.class));

      assertFalse(failure.getMessage().contains("notatoken"), failure.getMessage());
    }
  }

  @Test
  void theCustomizersChangeTheClientInTheirOrder() {
    APPLIED.clear();
    try (ApplicationContext context =
        Support.context("newsman.api-key", Support.KEY, "spec.name", "customizers")) {
      NewsmanClient client = context.getBean(NewsmanClient.class);

      assertEquals(List.of("first", "second"), APPLIED);
      assertEquals(Duration.ofSeconds(9), client.timeout());
    }
  }

  @Test
  void aClientOfTheApplicationTakesThePlaceOfOurs() {
    try (ApplicationContext context =
        Support.context(
            "newsman.api-key", Support.KEY, "newsman.list-id", "12345", "spec.name", "own")) {
      NewsmanClient client = context.getBean(NewsmanClient.class);

      assertEquals(1, context.getBeansOfType(NewsmanClient.class).size());
      assertEquals("42", client.userId());
      // What the bridge makes is made with the client of the application.
      assertTrue(context.containsBean(TransactionalMailer.class));
      assertTrue(context.containsBean(SubscriberImporter.class));
    }
  }

  @Test
  void aClientOfTheApplicationNeedsNoKeyInTheSettings() {
    try (ApplicationContext context = Support.context("spec.name", "own")) {
      assertEquals("42", context.getBean(NewsmanClient.class).userId());
      assertTrue(context.containsBean(OrderSync.class));
    }
  }

  @Test
  void aBeanThatReplacesOursIsTheOnlyOne() {
    try (ApplicationContext context =
        Support.context("newsman.api-key", Support.KEY, "spec.name", "replaces")) {
      assertEquals(1, context.getBeansOfType(NewsmanClient.class).size());
      assertEquals("43", context.getBean(NewsmanClient.class).userId());
      assertEquals(1, context.getBeansOfType(OrderSync.class).size());
      assertEquals(7, context.getBean(OrderSync.class).ordersPerCall());
    }
  }

  @Test
  void twoApplicationsDoNotShareTheirBeans() {
    try (ApplicationContext one = Support.context("newsman.api-key", Support.KEY);
        ApplicationContext two = Support.context("newsman.api-key", "2-otherkey")) {
      assertNotSame(one.getBean(NewsmanClient.class), two.getBean(NewsmanClient.class));
      assertEquals("2", two.getBean(NewsmanClient.class).userId());
    }
  }

  @Singleton
  @Order(2)
  @Requires(property = "spec.name", value = "customizers")
  static final class SecondCustomizer implements NewsmanClientCustomizer {
    @Override
    public void customize(NewsmanClient.Builder builder) {
      APPLIED.add("second");
      builder.timeout(Duration.ofSeconds(9));
    }
  }

  @Singleton
  @Order(1)
  @Requires(property = "spec.name", value = "customizers")
  static final class FirstCustomizer implements NewsmanClientCustomizer {
    @Override
    public void customize(NewsmanClient.Builder builder) {
      APPLIED.add("first");
      builder.timeout(Duration.ofSeconds(3));
    }
  }

  @Factory
  @Requires(property = "spec.name", value = "own")
  static final class OwnBeans {
    @Singleton
    NewsmanClient ownClient() {
      return NewsmanClient.of("42-ownkey");
    }
  }

  @Factory
  @Requires(property = "spec.name", value = "replaces")
  static final class ReplacingBeans {
    @Singleton
    @Replaces(NewsmanClient.class)
    NewsmanClient replacingClient() {
      return NewsmanClient.of("43-ownkey");
    }

    @Singleton
    @Replaces(OrderSync.class)
    OrderSync replacingOrderSync(NewsmanClient client) {
      return OrderSync.of(client, 7);
    }
  }
}
