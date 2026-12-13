package app.newsman.bridge.micronaut;

import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.webhook.Webhook;
import app.newsman.sdk.webhook.WebhookEvent;
import io.micronaut.context.annotation.Requires;
import io.micronaut.context.event.ApplicationEventPublisher;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MediaType;
import io.micronaut.http.annotation.Consumes;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Post;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The endpoint NewsMAN calls when something happens on a list. It is on when {@code
 * newsman.webhook.enabled} is true and {@code newsman.webhook.secret} is set, at the path {@code
 * newsman.webhook.path} (default {@code /newsman/webhook}). It checks the secret of the URL,
 * reads the events of the call and publishes each one as a {@link NewsmanWebhookEvent}, in
 * their order.
 *
 * <p>It answers 200 when every event was handled, 403 when the secret is wrong or missing, 413
 * when the body is larger than {@code newsman.webhook.max-bytes}, 400 when the body does not
 * hold a list of events, and 500 when a listener throws (the events after it are not
 * published), so that NewsMAN sends the call again. Anything but a POST is answered by
 * Micronaut (405).
 *
 * <p>NewsMAN does not sign its calls: the secret in the URL ({@code ?secret=...}) is what
 * proves where a call comes from. It is compared in constant time and never logged.
 *
 * <p>The calls run on Micronaut's blocking executor, so a listener may wait for a database. The
 * controller cannot be changed and is safe for use by many threads at once.
 */
@Controller("${newsman.webhook.path:" + NewsmanConfiguration.Webhook.DEFAULT_PATH + "}")
@Requires(classes = Controller.class)
@Requires(property = "newsman.webhook.enabled", value = "true")
@Requires(property = "newsman.webhook.secret", pattern = NewsmanConfiguration.HAS_TEXT)
@ExecuteOn(TaskExecutors.BLOCKING)
public final class NewsmanWebhookController {
  private static final Logger LOG = LoggerFactory.getLogger(NewsmanWebhookController.class);
  private static final String TOO_LARGE = "The webhook request is larger than the accepted size.";

  private final String secret;
  private final long maxBytes;
  private final ApplicationEventPublisher<NewsmanWebhookEvent> publisher;

  /**
   * Makes the controller.
   *
   * @param configuration the settings of the bridge
   * @param publisher where the events are published
   */
  public NewsmanWebhookController(
      NewsmanConfiguration configuration,
      ApplicationEventPublisher<NewsmanWebhookEvent> publisher) {
    NewsmanConfiguration.Webhook settings = configuration.getWebhook();
    this.secret = settings.getSecret() == null ? "" : settings.getSecret();
    this.maxBytes =
        settings.getMaxBytes() <= 0 ? Webhook.DEFAULT_MAX_BYTES : settings.getMaxBytes();
    this.publisher = publisher;
  }

  /**
   * Answers one webhook call.
   *
   * @param request the call, with its body
   * @return the answer: 200, 403, 413, 400 or 500
   */
  @Post
  @Consumes(MediaType.ALL)
  public HttpResponse<String> receive(HttpRequest<byte[]> request) {
    byte[] body = request.getBody().orElse(null);
    // From the query string only: a "secret" field of the body does not count.
    String given =
        Webhook.queryParameter(request.getUri().getRawQuery(), Webhook.DEFAULT_SECRET_PARAM);
    if (!Webhook.isSecretValid(secret, given)) {
      return answer(HttpStatus.FORBIDDEN, "Forbidden");
    }
    if (body != null && body.length > maxBytes) {
      return answer(HttpStatus.REQUEST_ENTITY_TOO_LARGE, TOO_LARGE);
    }
    List<WebhookEvent> events;
    try {
      events = Webhook.parse(body, request.getHeaders().get("Content-Type"), maxBytes);
    } catch (InvalidArgumentException e) {
      return answer(HttpStatus.BAD_REQUEST, e.getMessage());
    }
    for (WebhookEvent event : events) {
      try {
        publisher.publishEvent(new NewsmanWebhookEvent(event));
      } catch (RuntimeException e) {
        // What went wrong stays in the log: the answer goes to whoever called the URL.
        LOG.error("A listener of the NewsMAN webhook event \"{}\" failed.", event.type(), e);
        return answer(HttpStatus.INTERNAL_SERVER_ERROR, "An event could not be handled.");
      }
    }
    return HttpResponse.ok();
  }

  private static HttpResponse<String> answer(HttpStatus status, String message) {
    return HttpResponse.<String>status(status)
        .body(message + "\n")
        .contentType("text/plain; charset=utf-8")
        .header("X-Content-Type-Options", "nosniff");
  }

  /** The limit; never the secret. */
  @Override
  public String toString() {
    return "NewsmanWebhookController{maxBytes: " + maxBytes + "}";
  }
}
