package app.newsman.bridge.micronaut;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.commerce.OrderSync;
import app.newsman.sdk.data.SubscriberImporter;
import app.newsman.sdk.message.TransactionalMailer;
import app.newsman.sdk.testing.MockApi;
import io.micronaut.context.ApplicationContext;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * An application without an HTTP server, Micronaut Email and Micronaut Management: this test
 * runs apart, with their jars taken off the class path (see the surefire executions in the pom).
 */
class BareClasspathTest {
  @Test
  void theOptionalPartsOfMicronautAreNotOnTheClassPath() {
    for (String name :
        new String[] {
          "io.micronaut.http.annotation.Controller",
          "io.micronaut.email.TransactionalEmailSender",
          "io.micronaut.management.health.indicator.HealthIndicator",
          "org.reactivestreams.Publisher"
        }) {
      assertThrows(ClassNotFoundException.class, () -> Class.forName(name), name);
    }
  }

  @Test
  void theBridgeWorksWithoutThem() {
    MockApi api = new MockApi().reply(List.of(Map.of("list_id", "12345")));
    try (ApplicationContext context =
        Support.context(
            api,
            "newsman.api-key", Support.KEY,
            "newsman.list-id", "12345",
            "newsman.mail.enabled", "true",
            "newsman.webhook.enabled", "true",
            "newsman.webhook.secret", "s3cret-of-the-hook",
            "newsman.tracking.remarketing-id", "11-22-33-abcdef")) {
      assertEquals(1, context.getBean(NewsmanClient.class).list().all().asList().size());
      assertEquals(12345L, context.getBean(TransactionalMailer.class).listId());
      assertTrue(context.containsBean(SubscriberImporter.class));
      assertTrue(context.containsBean(OrderSync.class));
      assertTrue(context.getBean(NewsmanTracking.class).isEnabled());

      // Asking for every bean loads every definition that can be loaded.
      TreeSet<String> ours = new TreeSet<>();
      for (Object bean : context.getBeansOfType(Object.class)) {
        String name = bean.getClass().getName();
        if (name.startsWith("app.newsman.bridge.micronaut.")) {
          ours.add(name.substring("app.newsman.bridge.micronaut.".length()));
        }
      }
      assertEquals(
          new TreeSet<>(
              List.of(
                  "NewsmanConfiguration",
                  "NewsmanConfiguration$Health",
                  "NewsmanConfiguration$Mail",
                  "NewsmanConfiguration$Tracking",
                  "NewsmanConfiguration$Webhook",
                  "NewsmanFactory",
                  "NewsmanTracking")),
          ours);
      assertFalse(ours.contains("NewsmanWebhookController"));
    }
  }
}
