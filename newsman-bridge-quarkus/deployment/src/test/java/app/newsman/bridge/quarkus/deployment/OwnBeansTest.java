package app.newsman.bridge.quarkus.deployment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.commerce.OrderSync;
import app.newsman.sdk.message.TransactionalMailer;
import app.newsman.sdk.testing.MockApi;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/** An application that makes the client and a service itself. */
class OwnBeansTest {
  @RegisterExtension
  static final QuarkusExtensionTest APP =
      TestApp.with(OwnBeans.class)
          .overrideConfigKey("quarkus.newsman.api-key", "7-abcdef")
          .overrideConfigKey("quarkus.newsman.list-id", "12345");

  /** The beans of the application. */
  @Singleton
  public static class OwnBeans {
    static final MockApi API = new MockApi();
    static final NewsmanClient CLIENT = API.clientBuilder().userAgentSuffix("own/1.0").build();

    @Produces
    @Singleton
    NewsmanClient ownClient() {
      return CLIENT;
    }

    @Produces
    @Singleton
    OrderSync ownOrderSync(NewsmanClient client) {
      return OrderSync.of(client, 10);
    }
  }

  @Inject NewsmanClient client;
  @Inject OrderSync orders;
  @Inject TransactionalMailer mailer;

  @Test
  void theClientOfTheApplicationTakesThePlaceOfTheBridges() {
    assertSame(OwnBeans.CLIENT, client);
    assertEquals("1", client.userId());
  }

  @Test
  void aServiceOfTheApplicationTakesThePlaceOfTheBridges() {
    assertEquals(10, orders.ordersPerCall());
  }

  @Test
  void theOtherServicesOfTheBridgeUseTheClientOfTheApplication() {
    assertEquals(12345L, mailer.listId());
  }
}
