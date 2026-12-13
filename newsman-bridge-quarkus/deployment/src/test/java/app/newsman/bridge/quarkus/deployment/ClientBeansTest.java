package app.newsman.bridge.quarkus.deployment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import app.newsman.bridge.quarkus.NewsmanClientCustomizer;
import app.newsman.bridge.quarkus.NewsmanTracking;
import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.commerce.OrderSync;
import app.newsman.sdk.data.SubscriberImporter;
import app.newsman.sdk.message.TransactionalMailer;
import app.newsman.sdk.testing.MockApi;
import io.quarkus.arc.Arc;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class ClientBeansTest {
  @RegisterExtension
  static final QuarkusExtensionTest APP =
      TestApp.with(MockTransport.class, Suffix.class)
          .overrideConfigKey("quarkus.newsman.api-key", "abcdef")
          .overrideConfigKey("quarkus.newsman.user-id", "7")
          .overrideConfigKey("quarkus.newsman.list-id", "12345")
          .overrideConfigKey("quarkus.newsman.timeout", "5s")
          .overrideConfigKey("quarkus.newsman.mail.smtp-account-id", "acc1")
          .overrideConfigKey("quarkus.newsman.tracking.remarketing-id", "1-12345-7-abcdef");

  /** What an application changes on the client. */
  @Singleton
  public static class Suffix implements NewsmanClientCustomizer {
    @Override
    public void customize(NewsmanClient.Builder builder) {
      builder.userAgentSuffix("my-shop/2.1");
    }
  }

  @Inject MockApi api;
  @Inject NewsmanClient client;
  @Inject TransactionalMailer mailer;
  @Inject SubscriberImporter importer;
  @Inject OrderSync orders;
  @Inject NewsmanTracking tracking;

  @BeforeEach
  void emptyTheMock() {
    api.reset();
  }

  @Test
  void theClientIsMadeFromTheSettingsAndTalksThroughTheTransportBean() {
    api.reply(List.of(Map.of("list_id", "12345")));

    assertEquals(1, client.list().all().asList().size());

    assertEquals("7", client.userId());
    assertEquals(Duration.ofSeconds(5), client.timeout());
    assertEquals("list.all", api.lastRequest().operation());
    assertEquals(Duration.ofSeconds(5), api.lastRequest().timeout());
    assertFalse(client.toString().contains("abcdef"));
  }

  @Test
  void theCustomizerOfTheApplicationIsApplied() {
    assertTrue(client.userAgent().contains("my-shop/2.1"), client.userAgent());
  }

  @Test
  void thereIsOneClientForTheApplication() {
    assertSame(client, Arc.container().instance(NewsmanClient.class).get());
  }

  @Test
  void theServicesOfTheSdkAreBeans() {
    assertEquals(12345L, mailer.listId());
    assertEquals("acc1", mailer.accountId());
    assertNotNull(importer);
    assertNotNull(orders);
  }

  @Test
  void theTrackingScriptComesFromTheSettings() {
    assertTrue(tracking.isEnabled());
    assertTrue(tracking.render("n0nce").contains("nonce=\"n0nce\""));
    assertTrue(tracking.render().contains("1-12345-7-abcdef"));
  }
}
