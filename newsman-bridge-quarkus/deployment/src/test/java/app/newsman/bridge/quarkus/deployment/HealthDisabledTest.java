package app.newsman.bridge.quarkus.deployment;

import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;

import app.newsman.sdk.testing.MockApi;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class HealthDisabledTest {
  @RegisterExtension
  static final QuarkusExtensionTest APP =
      TestApp.with(MockTransport.class)
          .overrideConfigKey("quarkus.newsman.api-key", "7-abcdef")
          .overrideConfigKey("quarkus.newsman.health.enabled", "false");

  @Inject MockApi api;

  @Test
  void theCheckIsNotPartOfTheApplication() {
    RestAssured.get("/q/health/ready")
        .then()
        .statusCode(200)
        .body("checks.findAll { it.name == 'newsman' }.size()", equalTo(0));

    assertEquals(0, api.requests().size());
  }
}
