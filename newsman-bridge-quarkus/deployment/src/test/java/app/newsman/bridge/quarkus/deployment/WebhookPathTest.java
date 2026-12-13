package app.newsman.bridge.quarkus.deployment;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/** The route at another path, under the root path of the application. */
class WebhookPathTest {
  @RegisterExtension
  static final QuarkusExtensionTest APP =
      TestApp.with(WebhookObserver.class)
          .overrideConfigKey("quarkus.http.root-path", "/shop")
          .overrideConfigKey("quarkus.newsman.webhook.enabled", "true")
          .overrideConfigKey("quarkus.newsman.webhook.path", "/hooks/newsman")
          .overrideConfigKey("quarkus.newsman.webhook.secret", "s3cret");

  @Inject WebhookObserver observer;

  @Test
  void theRouteIsWhereTheSettingsPutIt() {
    String events = "[{\"type\": \"subscribe\", \"data\": {\"email\": \"ana@example.org\"}}]";

    RestAssured.given()
        .basePath("/")
        .queryParam("secret", "s3cret")
        .formParam("newsman_events", events)
        .post("/shop/hooks/newsman")
        .then()
        .statusCode(200);
    // Nothing of the bridge at the default path: Quarkus itself answers.
    RestAssured.given()
        .basePath("/")
        .queryParam("secret", "s3cret")
        .get("/shop/newsman/webhook")
        .then()
        .statusCode(404);

    assertEquals(1, observer.events.size());
    assertEquals("subscribe", observer.events.get(0).type());
  }
}
