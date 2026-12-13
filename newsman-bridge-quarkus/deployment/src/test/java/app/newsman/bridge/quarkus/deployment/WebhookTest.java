package app.newsman.bridge.quarkus.deployment;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class WebhookTest {
  private static final String SECRET = "a-long-random-text";
  private static final String UNSUB =
      "{\"type\": \"unsub\", \"data\": {\"email\": \"ana@example.org\"}}";
  private static final String BOUNCE =
      "{\"type\": \"bounce\", \"data\": {\"email\": \"john@example.org\"}}";
  private static final String FAILING =
      "{\"type\": \"unsub\", \"data\": {\"email\": \"fail@example.org\"}}";

  @RegisterExtension
  static final QuarkusExtensionTest APP =
      TestApp.with(WebhookObserver.class)
          .overrideConfigKey("quarkus.newsman.webhook.enabled", "true")
          .overrideConfigKey("quarkus.newsman.webhook.secret", SECRET)
          .overrideConfigKey("quarkus.newsman.webhook.max-bytes", "600");

  @Inject WebhookObserver observer;

  @BeforeEach
  void forget() {
    observer.events.clear();
    observer.onEventLoop.clear();
  }

  @Test
  void aFormCallWithTheRightSecretFiresItsEvents() {
    RestAssured.given()
        .queryParam("secret", SECRET)
        .formParam("newsman_events", "[" + UNSUB + "]")
        .post("/newsman/webhook")
        .then()
        .statusCode(200)
        .body(equalTo(""));

    assertEquals(1, observer.events.size());
    assertEquals("unsub", observer.events.get(0).type());
    assertEquals("ana@example.org", observer.events.get(0).email());
    assertTrue(observer.events.get(0).shouldStopSending());
  }

  @Test
  void severalEventsAreFiredInTheirOrderOnAWorkerThread() {
    RestAssured.given()
        .queryParam("secret", SECRET)
        .formParam("newsman_events", "[" + UNSUB + ", " + BOUNCE + "]")
        .post("/newsman/webhook")
        .then()
        .statusCode(200);

    assertEquals(2, observer.events.size());
    assertEquals("unsub", observer.events.get(0).type());
    assertEquals("bounce", observer.events.get(1).type());
    assertEquals("john@example.org", observer.events.get(1).email());
    assertFalse(observer.onEventLoop.contains(true));
  }

  @Test
  void aJsonBodyIsReadToo() {
    RestAssured.given()
        .queryParam("secret", SECRET)
        .contentType(ContentType.JSON)
        .body("{\"newsman_events\": [" + BOUNCE + "]}")
        .post("/newsman/webhook")
        .then()
        .statusCode(200);
    RestAssured.given()
        .queryParam("secret", SECRET)
        .contentType(ContentType.JSON)
        .body("[" + UNSUB + "]")
        .post("/newsman/webhook")
        .then()
        .statusCode(200);

    assertEquals(2, observer.events.size());
    assertEquals("bounce", observer.events.get(0).type());
    assertEquals("unsub", observer.events.get(1).type());
  }

  @Test
  void aWrongSecretIsForbidden() {
    RestAssured.given()
        .queryParam("secret", "something-else")
        .formParam("newsman_events", "[" + UNSUB + "]")
        .post("/newsman/webhook")
        .then()
        .statusCode(403)
        .header("X-Content-Type-Options", "nosniff")
        .body(equalTo("Forbidden\n"))
        .body(not(containsString(SECRET)));

    assertEquals(0, observer.events.size());
  }

  @Test
  void aMissingSecretIsForbiddenAndASecretInTheBodyDoesNotCount() {
    RestAssured.given()
        .formParam("newsman_events", "[" + UNSUB + "]")
        .post("/newsman/webhook")
        .then()
        .statusCode(403);
    RestAssured.given()
        .formParam("secret", SECRET)
        .formParam("newsman_events", "[" + UNSUB + "]")
        .post("/newsman/webhook")
        .then()
        .statusCode(403);

    assertEquals(0, observer.events.size());
  }

  @Test
  void aBodyLargerThanTheLimitIsRefused() {
    String large = "[" + UNSUB + ", {\"type\": \"x\", \"pad\": \"" + "a".repeat(700) + "\"}]";

    RestAssured.given()
        .queryParam("secret", SECRET)
        .formParam("newsman_events", large)
        .post("/newsman/webhook")
        .then()
        .statusCode(413)
        .body(equalTo("The webhook request is larger than the accepted size.\n"));

    assertEquals(0, observer.events.size());
  }

  @Test
  void aLargeBodyThatDeclaresNoLengthIsRefusedWhileItIsRead() throws Exception {
    byte[] large =
        ("newsman_events=[" + UNSUB + "]&pad=" + "a".repeat(5000))
            .getBytes(StandardCharsets.UTF_8);
    HttpRequest request =
        HttpRequest.newBuilder(
                URI.create(
                    "http://127.0.0.1:" + RestAssured.port + "/newsman/webhook?secret=" + SECRET))
            .version(HttpClient.Version.HTTP_1_1)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(large)))
            .build();

    HttpResponse<String> answer =
        HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());

    assertEquals(413, answer.statusCode());
    assertEquals("The webhook request is larger than the accepted size.\n", answer.body());
    assertEquals(0, observer.events.size());
  }

  @Test
  void aBodyThatHoldsNoListOfEventsIsABadRequest() {
    RestAssured.given()
        .queryParam("secret", SECRET)
        .formParam("newsman_events", "not json")
        .post("/newsman/webhook")
        .then()
        .statusCode(400)
        .body(containsString("not a JSON list"));
  }

  @Test
  void aCallWithoutEventsIsAnsweredWithNothingHandled() {
    RestAssured.given()
        .queryParam("secret", SECRET)
        .formParam("something", "else")
        .post("/newsman/webhook")
        .then()
        .statusCode(200);
    RestAssured.given()
        .queryParam("secret", SECRET)
        .post("/newsman/webhook")
        .then()
        .statusCode(200);

    assertEquals(0, observer.events.size());
  }

  @Test
  void anythingButAPostIsNotAllowed() {
    RestAssured.given()
        .queryParam("secret", SECRET)
        .get("/newsman/webhook")
        .then()
        .statusCode(405)
        .header("Allow", "POST");
  }

  @Test
  void anObserverThatThrowsMakesNewsmanSendTheCallAgain() {
    RestAssured.given()
        .queryParam("secret", SECRET)
        .formParam("newsman_events", "[" + UNSUB + ", " + FAILING + ", " + BOUNCE + "]")
        .post("/newsman/webhook")
        .then()
        .statusCode(500)
        .body(equalTo("An event could not be handled.\n"))
        .body(not(containsString("could not save")));

    assertEquals(1, observer.events.size());
    assertEquals("ana@example.org", observer.events.get(0).email());
  }
}
