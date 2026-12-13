package app.newsman.bridge.quarkus.deployment;

import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import app.newsman.bridge.quarkus.NewsmanMailer;
import app.newsman.bridge.quarkus.NewsmanNotConfiguredException;
import app.newsman.bridge.quarkus.NewsmanTracking;
import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.message.TransactionalMailer;
import io.quarkus.mailer.Mail;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/** An application that has the extension and no setting of it. */
class WithoutSettingsTest {
  @RegisterExtension static final QuarkusExtensionTest APP = TestApp.with();

  @Inject Instance<NewsmanClient> client;
  @Inject Instance<TransactionalMailer> transactional;
  @Inject NewsmanMailer mailer;
  @Inject NewsmanTracking tracking;

  @Test
  void theApplicationStartsAndTheClientFailsAtItsFirstUseWithAClearMessage() {
    NewsmanNotConfiguredException e =
        assertThrows(NewsmanNotConfiguredException.class, client::get);

    assertTrue(e.getMessage().contains("quarkus.newsman.api-key"), e.getMessage());
    assertThrows(NewsmanNotConfiguredException.class, transactional::get);
  }

  @Test
  void theMailerFailsAtTheSendNotAtTheInjection() {
    Mail mail = Mail.withText("john@example.org", "Hello", "Hi").setFrom("shop@example.org");

    assertThrows(NewsmanNotConfiguredException.class, () -> mailer.send(mail));
  }

  @Test
  void theTrackingScriptPrintsNothing() {
    assertFalse(tracking.isEnabled());
    assertEquals("", tracking.render());
  }

  @Test
  void theWebhookRouteIsNotMounted() {
    // Quarkus itself answers: 404 to a GET, and to a POST that no route takes 405.
    RestAssured.given()
        .queryParam("secret", "s3cret")
        .get("/newsman/webhook")
        .then()
        .statusCode(404);
    RestAssured.given()
        .queryParam("secret", "s3cret")
        .formParam("newsman_events", "[]")
        .post("/newsman/webhook")
        .then()
        .statusCode(405);
  }

  @Test
  void theHealthCheckDoesNotHoldTheApplicationBack() {
    RestAssured.get("/q/health/ready")
        .then()
        .statusCode(200)
        .body("checks.find { it.name == 'newsman' }.status", equalTo("UP"))
        .body("checks.find { it.name == 'newsman' }.data.configured", equalTo(false));
  }
}
