package app.newsman.bridge.springboot;

import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.webhook.Webhook;
import app.newsman.sdk.webhook.WebhookEvent;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.web.HttpRequestHandler;

/**
 * The endpoint NewsMAN calls when something happens on a list (Spring MVC). It checks the secret
 * of the URL, reads the events of the call and publishes each one as a {@link
 * NewsmanWebhookEvent}, in their order.
 *
 * <p>It answers 200 when every event was handled, 403 when the secret is wrong or missing, 413
 * when the body is larger than the limit, 400 when the body does not hold a list of events, 405
 * to anything but a POST, and 500 when a listener throws (the events after it are not
 * published), so that NewsMAN sends the call again.
 *
 * <p>NewsMAN does not sign its calls: the secret in the URL ({@code ?secret=...}) is what
 * proves where a call comes from. It is compared in constant time and never logged.
 *
 * <p>The endpoint cannot be changed and is safe for use by many threads at once.
 */
public final class NewsmanWebhookEndpoint implements HttpRequestHandler {
  private static final Log logger = LogFactory.getLog(NewsmanWebhookEndpoint.class);
  private static final String TOO_LARGE = "The webhook request is larger than the accepted size.";

  private final String secret;
  private final long maxBytes;
  private final ApplicationEventPublisher publisher;

  /**
   * Makes the endpoint.
   *
   * @param secret the secret the webhook URL was registered with
   * @param maxBytes the largest body read, in bytes; 0 or less for 5 MB
   * @param publisher where the events are published: the application context
   * @throws IllegalArgumentException when the secret is empty or there is no publisher
   */
  public NewsmanWebhookEndpoint(String secret, long maxBytes, ApplicationEventPublisher publisher) {
    if (secret == null || secret.isEmpty()) {
      throw new IllegalArgumentException(
          "The NewsMAN webhook endpoint needs a secret: set newsman.webhook.secret.");
    }
    if (publisher == null) {
      throw new IllegalArgumentException("The NewsMAN webhook endpoint needs an event publisher.");
    }
    this.secret = secret;
    this.maxBytes = maxBytes <= 0 ? Webhook.DEFAULT_MAX_BYTES : maxBytes;
    this.publisher = publisher;
  }

  /**
   * Answers one webhook call.
   *
   * @param request the call
   * @param response its answer
   * @throws IOException when the answer could not be written
   */
  @Override
  public void handleRequest(HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    if (!"POST".equalsIgnoreCase(request.getMethod())) {
      response.setHeader("Allow", "POST");
      answer(response, 405, "Method Not Allowed");
      return;
    }
    // From the query string only: a "secret" field of the body does not count.
    String given = Webhook.queryParameter(request.getQueryString(), Webhook.DEFAULT_SECRET_PARAM);
    if (!Webhook.isSecretValid(secret, given)) {
      answer(response, 403, "Forbidden");
      return;
    }
    List<WebhookEvent> events;
    String contentType = request.getContentType();
    long declared = request.getContentLengthLong();
    CountingStream body = new CountingStream(streamOf(request));
    try {
      events = Webhook.read(body, contentType, declared, maxBytes);
    } catch (InvalidArgumentException e) {
      boolean tooLarge = declared > maxBytes || body.count > maxBytes;
      answer(response, tooLarge ? 413 : 400, e.getMessage());
      return;
    } catch (IOException e) {
      answer(response, 400, "The webhook request could not be read.");
      return;
    }
    if (body.count == 0 && isForm(contentType)) {
      // A filter in front already read the form: the servlet container holds its fields.
      String field = request.getParameter(Webhook.FIELD);
      if (field != null && field.getBytes(StandardCharsets.UTF_8).length > maxBytes) {
        answer(response, 413, TOO_LARGE);
        return;
      }
      try {
        events = Webhook.fromForm(field == null ? Map.of() : Map.of(Webhook.FIELD, field));
      } catch (InvalidArgumentException e) {
        answer(response, 400, e.getMessage());
        return;
      }
    }
    for (WebhookEvent event : events) {
      try {
        publisher.publishEvent(new NewsmanWebhookEvent(this, event));
      } catch (RuntimeException e) {
        // What went wrong stays in the log: the answer goes to whoever called the URL.
        logger.error(
            "A listener of the NewsMAN webhook event \"" + event.type() + "\" failed.", e);
        answer(response, 500, "An event could not be handled.");
        return;
      }
    }
    response.setStatus(200);
  }

  private static InputStream streamOf(HttpServletRequest request) throws IOException {
    try {
      return request.getInputStream();
    } catch (IllegalStateException e) {
      // Somebody in front read the body through its reader.
      return InputStream.nullInputStream();
    }
  }

  private static boolean isForm(String contentType) {
    return contentType != null
        && contentType.toLowerCase(Locale.ROOT).contains("application/x-www-form-urlencoded");
  }

  private static void answer(HttpServletResponse response, int status, String message)
      throws IOException {
    byte[] body = (message + "\n").getBytes(StandardCharsets.UTF_8);
    response.setStatus(status);
    response.setContentType("text/plain; charset=utf-8");
    response.setHeader("X-Content-Type-Options", "nosniff");
    response.setContentLength(body.length);
    response.getOutputStream().write(body);
  }

  /** The limit; never the secret. */
  @Override
  public String toString() {
    return "NewsmanWebhookEndpoint{maxBytes: " + maxBytes + "}";
  }

  /** Counts the bytes read, to tell a body that is too large from one that cannot be read. */
  private static final class CountingStream extends FilterInputStream {
    long count;

    CountingStream(InputStream in) {
      super(in);
    }

    @Override
    public int read() throws IOException {
      int b = super.read();
      if (b >= 0) {
        count++;
      }
      return b;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
      int n = super.read(buffer, offset, length);
      if (n > 0) {
        count += n;
      }
      return n;
    }
  }
}
