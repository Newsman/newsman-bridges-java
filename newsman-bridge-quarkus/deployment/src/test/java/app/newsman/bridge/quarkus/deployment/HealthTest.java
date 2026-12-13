package app.newsman.bridge.quarkus.deployment;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;

import app.newsman.sdk.testing.MockApi;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class HealthTest {
  private static final String CHECK = "checks.find { it.name == 'newsman' }";

  @RegisterExtension
  static final QuarkusExtensionTest APP =
      TestApp.with(MockTransport.class)
          .overrideConfigKey("quarkus.newsman.api-key", "7-abcdef")
          .overrideConfigKey("quarkus.newsman.health.cache", "0");

  @Inject MockApi api;

  @BeforeEach
  void emptyTheMock() {
    api.reset();
  }

  @Test
  void theApplicationIsReadyWhenNewsmanAnswers() {
    api.reply(List.of(Map.of("list_id", "12345"), Map.of("list_id", "12346")));

    RestAssured.get("/q/health/ready")
        .then()
        .statusCode(200)
        .body(CHECK + ".status", equalTo("UP"))
        .body(CHECK + ".data.lists", equalTo(2))
        .body(CHECK + ".data.userId", equalTo("7"))
        .body(not(containsString("abcdef")));

    assertEquals("list.all", api.lastRequest().operation());
  }

  @Test
  void theApplicationIsNotReadyWhenNewsmanRefusesTheKey() {
    api.replyError(21, "Invalid authorization header");

    RestAssured.get("/q/health/ready")
        .then()
        .statusCode(503)
        .body(CHECK + ".status", equalTo("DOWN"))
        .body(CHECK + ".data.code", equalTo(21))
        .body(not(containsString("abcdef")));
  }

  @Test
  void theApplicationIsNotReadyWhenNewsmanDoesNotAnswerAndTheProbeIsNotTriedAgain() {
    api.fail();

    RestAssured.get("/q/health/ready")
        .then()
        .statusCode(503)
        .body(CHECK + ".status", equalTo("DOWN"))
        .body(CHECK + ".data.error", containsString("TransportException"));

    assertEquals(1, api.requests().size());
  }

  @Test
  void theCheckIsAReadinessCheckOnly() {
    RestAssured.get("/q/health/live")
        .then()
        .statusCode(200)
        .body("checks.findAll { it.name == 'newsman' }.size()", equalTo(0));

    assertEquals(0, api.requests().size());
  }
}
