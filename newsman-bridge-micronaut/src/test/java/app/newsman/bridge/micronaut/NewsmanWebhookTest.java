package app.newsman.bridge.micronaut;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import app.newsman.sdk.webhook.WebhookEvent;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.annotation.Requires;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.MutableHttpRequest;
import io.micronaut.http.client.BlockingHttpClient;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.exceptions.HttpClientResponseException;
import io.micronaut.runtime.event.annotation.EventListener;
import io.micronaut.runtime.server.EmbeddedServer;
import jakarta.inject.Singleton;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class NewsmanWebhookTest {
  private static final String SECRET = "s3cret-of-the-hook";
  private static final String FORM = "application/x-www-form-urlencoded";
  private static final String EVENTS =
      "[{\"type\":\"unsub\",\"data\":{\"email\":\"ana@example.org\"}},"
          + "{\"type\":\"bounce\",\"data\":{\"email\":\"dan@example.org\"}},"
          + "{\"type\":\"subscribe\",\"data\":{\"email\":\"eva@example.org\"}}]";

  private static EmbeddedServer server;
  private static HttpClient client;
  private static Recorder recorder;

  /** What the server answered. */
  private record Answer(int status, String body, String contentType, String noSniff) {}

  @BeforeAll
  static void startTheServer() throws Exception {
    server = start("newsman.webhook.enabled", "true", "newsman.webhook.secret", SECRET);
    client = HttpClient.create(new URI("http://127.0.0.1:" + server.getPort()).toURL());
    recorder = server.getApplicationContext().getBean(Recorder.class);
  }

  @AfterAll
  static void stopTheServer() {
    client.close();
    server.close();
  }

  @BeforeEach
  void forgetTheEventsOfTheTestBefore() {
    recorder.events.clear();
    recorder.failOn = null;
  }

  private static EmbeddedServer start(Object... namesAndValues) {
    var settings = Support.settings(namesAndValues);
    settings.put("spec.name", "webhook");
    settings.put("micronaut.server.host", "127.0.0.1");
    settings.put("micronaut.server.port", Support.freePort());
    return ApplicationContext.run(EmbeddedServer.class, settings);
  }

  private static String form(String events) {
    return "newsman_events=" + URLEncoder.encode(events, StandardCharsets.UTF_8);
  }

  private static Answer post(String uri, String contentType, String body) {
    return post(client.toBlocking(), uri, contentType, body);
  }

  private static Answer post(BlockingHttpClient http, String uri, String contentType, String body) {
    MutableHttpRequest<String> request = HttpRequest.POST(uri, body);
    if (contentType != null) {
      request.header("Content-Type", contentType);
    }
    HttpResponse<String> response;
    try {
      response = http.exchange(request, String.class);
    } catch (HttpClientResponseException e) {
      @SuppressWarnings("unchecked")
      HttpResponse<String> failed = (HttpResponse<String>) e.getResponse();
      response = failed;
    }
    return new Answer(
        response.getStatus().getCode(),
        response.getBody(String.class).orElse(""),
        response.getHeaders().get("Content-Type"),
        response.getHeaders().get("X-Content-Type-Options"));
  }

  private static List<String> types() {
    return recorder.events.stream().map(WebhookEvent::type).toList();
  }

  @Test
  void aFormCallWithTheSecretPublishesItsEventsInTheirOrder() {
    Answer answer = post("/newsman/webhook?secret=" + SECRET, FORM, form(EVENTS));

    assertEquals(200, answer.status());
    assertEquals("", answer.body());
    assertEquals(List.of("unsub", "bounce", "subscribe"), types());
    assertEquals("ana@example.org", recorder.events.get(0).email());
    assertTrue(recorder.events.get(0).shouldStopSending());
  }

  @Test
  void aJsonCallIsReadToo() {
    Answer answer = post("/newsman/webhook?secret=" + SECRET, "application/json", EVENTS);

    assertEquals(200, answer.status());
    assertEquals(List.of("unsub", "bounce", "subscribe"), types());
  }

  @Test
  void aJsonObjectWithTheFieldIsReadToo() {
    Answer answer =
        post(
            "/newsman/webhook?secret=" + SECRET,
            "application/json; charset=utf-8",
            "{\"newsman_events\":" + EVENTS + "}");

    assertEquals(200, answer.status());
    assertEquals(3, recorder.events.size());
  }

  @Test
  void oneEventOnItsOwnIsPublished() {
    Answer answer =
        post(
            "/newsman/webhook?secret=" + SECRET,
            FORM,
            form("{\"type\":\"spam\",\"data\":{\"email\":\"ana@example.org\"}}"));

    assertEquals(200, answer.status());
    assertEquals(List.of("spam"), types());
  }

  @Test
  void aWrongSecretIsRefusedAndNothingIsPublished() {
    Answer answer = post("/newsman/webhook?secret=wrong", FORM, form(EVENTS));

    assertEquals(403, answer.status());
    assertEquals("Forbidden\n", answer.body());
    assertTrue(answer.contentType().startsWith("text/plain"), answer.contentType());
    assertEquals("nosniff", answer.noSniff());
    assertTrue(recorder.events.isEmpty());
  }

  @Test
  void aMissingSecretIsRefused() {
    Answer answer = post("/newsman/webhook", FORM, form(EVENTS));

    assertEquals(403, answer.status());
    assertTrue(recorder.events.isEmpty());
  }

  @Test
  void aSecretInTheBodyDoesNotCount() {
    Answer answer = post("/newsman/webhook", FORM, "secret=" + SECRET + "&" + form(EVENTS));

    assertEquals(403, answer.status());
    assertTrue(recorder.events.isEmpty());
  }

  @Test
  void aBodyThatHoldsNoListOfEventsIsABadRequest() {
    Answer answer = post("/newsman/webhook?secret=" + SECRET, FORM, "newsman_events=%7Bnot+json");

    assertEquals(400, answer.status());
    assertFalse(answer.body().isEmpty());
    assertTrue(recorder.events.isEmpty());
  }

  @Test
  void aCallWithoutEventsIsAnsweredWithNothingPublished() {
    assertEquals(200, post("/newsman/webhook?secret=" + SECRET, FORM, "other=1").status());
    assertEquals(200, post("/newsman/webhook?secret=" + SECRET, FORM, "").status());
    assertEquals(200, post("/newsman/webhook?secret=" + SECRET, null, "").status());
    assertTrue(recorder.events.isEmpty());
  }

  @Test
  void aBodyOfAnotherContentTypeIsReadAsAForm() {
    Answer answer = post("/newsman/webhook?secret=" + SECRET, "text/plain", form(EVENTS));

    assertEquals(200, answer.status());
    assertEquals(3, recorder.events.size());
  }

  @Test
  void aListenerThatFailsAnswers500AndTheEventsAfterItAreNotPublished() {
    recorder.failOn = "bounce";

    Answer answer = post("/newsman/webhook?secret=" + SECRET, FORM, form(EVENTS));

    assertEquals(500, answer.status());
    assertEquals("An event could not be handled.\n", answer.body());
    assertFalse(answer.body().contains("boom"));
    assertEquals(List.of("unsub"), types());
  }

  @Test
  void theListenersRunOffTheEventLoop() {
    post("/newsman/webhook?secret=" + SECRET, FORM, form(EVENTS));

    assertFalse(recorder.thread.contains("EventLoop"), recorder.thread);
  }

  @Test
  void aBodyLargerThanTheLimitIsRefused() throws Exception {
    try (EmbeddedServer small =
            start(
                "newsman.webhook.enabled", "true",
                "newsman.webhook.secret", SECRET,
                "newsman.webhook.max-bytes", "300");
        HttpClient http =
            HttpClient.create(new URI("http://127.0.0.1:" + small.getPort()).toURL())) {
      Recorder events = small.getApplicationContext().getBean(Recorder.class);
      String large = form(EVENTS.replace("ana@", "a".repeat(400) + "@"));

      Answer refused =
          post(http.toBlocking(), "/newsman/webhook?secret=" + SECRET, FORM, large);
      Answer unknown = post(http.toBlocking(), "/newsman/webhook?secret=wrong", FORM, large);
      Answer taken =
          post(
              http.toBlocking(),
              "/newsman/webhook?secret=" + SECRET,
              FORM,
              form("[{\"type\":\"unsub\",\"data\":{\"email\":\"ana@example.org\"}}]"));

      assertEquals(413, refused.status());
      assertEquals("The webhook request is larger than the accepted size.\n", refused.body());
      assertEquals(403, unknown.status());
      assertEquals(200, taken.status());
      assertEquals(1, events.events.size());
    }
  }

  @Test
  void thePathOfTheSettingsIsUsed() throws Exception {
    try (EmbeddedServer moved =
            start(
                "newsman.webhook.enabled", "true",
                "newsman.webhook.secret", SECRET,
                "newsman.webhook.path", "/hooks/newsman");
        HttpClient http =
            HttpClient.create(new URI("http://127.0.0.1:" + moved.getPort()).toURL())) {
      Answer there = post(http.toBlocking(), "/hooks/newsman?secret=" + SECRET, FORM, form(EVENTS));
      Answer gone =
          post(http.toBlocking(), "/newsman/webhook?secret=" + SECRET, FORM, form(EVENTS));

      assertEquals(200, there.status());
      assertEquals(404, gone.status());
    }
  }

  @Test
  void withoutASecretTheEndpointIsNotThere() throws Exception {
    try (EmbeddedServer open = start("newsman.webhook.enabled", "true");
        HttpClient http =
            HttpClient.create(new URI("http://127.0.0.1:" + open.getPort()).toURL())) {
      assertFalse(open.getApplicationContext().containsBean(NewsmanWebhookController.class));
      assertEquals(404, post(http.toBlocking(), "/newsman/webhook", FORM, form(EVENTS)).status());
      assertEquals(
          404, post(http.toBlocking(), "/newsman/webhook?secret=", FORM, form(EVENTS)).status());
    }
    try (EmbeddedServer blank =
        start("newsman.webhook.enabled", "true", "newsman.webhook.secret", " ")) {
      assertFalse(blank.getApplicationContext().containsBean(NewsmanWebhookController.class));
    }
  }

  @Test
  void theEndpointIsOffUnlessItIsEnabled() {
    try (ApplicationContext context = Support.context("newsman.webhook.secret", SECRET)) {
      assertFalse(context.containsBean(NewsmanWebhookController.class));
    }
    try (ApplicationContext context =
        Support.context("newsman.webhook.enabled", "false", "newsman.webhook.secret", SECRET)) {
      assertFalse(context.containsBean(NewsmanWebhookController.class));
    }
  }

  @Test
  void theControllerDoesNotShowTheSecret() {
    String text = server.getApplicationContext().getBean(NewsmanWebhookController.class).toString();

    assertFalse(text.contains(SECRET), text);
  }

  /** A listener of an application: it keeps what it was given. */
  @Singleton
  @Requires(property = "spec.name", value = "webhook")
  static class Recorder {
    final List<WebhookEvent> events = new CopyOnWriteArrayList<>();
    volatile String failOn;
    volatile String thread = "";

    @EventListener
    void onNewsman(NewsmanWebhookEvent webhook) {
      thread = Thread.currentThread().getName();
      if (webhook.type().equals(failOn)) {
        throw new IllegalStateException("boom");
      }
      events.add(webhook.event());
    }
  }
}
