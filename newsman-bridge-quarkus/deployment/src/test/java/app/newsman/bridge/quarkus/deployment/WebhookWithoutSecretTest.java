package app.newsman.bridge.quarkus.deployment;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/** The route turned on in an environment that has no secret. */
class WebhookWithoutSecretTest {
  @RegisterExtension
  static final QuarkusExtensionTest APP =
      TestApp.with(WebhookObserver.class)
          .overrideConfigKey("quarkus.newsman.webhook.enabled", "true");

  @Inject WebhookObserver observer;

  @Test
  void withoutASecretEveryCallIsAnsweredNotFound() {
    String events = "[{\"type\": \"unsub\", \"data\": {\"email\": \"ana@example.org\"}}]";

    RestAssured.given()
        .formParam("newsman_events", events)
        .post("/newsman/webhook")
        .then()
        .statusCode(404);
    RestAssured.given()
        .queryParam("secret", "")
        .formParam("newsman_events", events)
        .post("/newsman/webhook")
        .then()
        .statusCode(404);

    assertEquals(0, observer.events.size());
  }
}
