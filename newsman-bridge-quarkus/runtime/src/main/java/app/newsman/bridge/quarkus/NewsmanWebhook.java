package app.newsman.bridge.quarkus;

import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.webhook.Webhook;
import app.newsman.sdk.webhook.WebhookEvent;
import io.quarkus.arc.Arc;
import io.quarkus.arc.ManagedContext;
import io.vertx.core.Handler;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.handler.BodyHandler;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import org.jboss.logging.Logger;

/**
 * The webhook route: what it answers to a NewsMAN webhook call.
 *
 * <p>200 when every event was handled, 404 when no secret is set, 405 for anything but a POST,
 * 403 when the secret is wrong or missing, 413 when the body is larger than the limit, 400 when
 * the body does not hold a list of events, and 500 when an observer throws (the events after it
 * are not fired).
 */
final class NewsmanWebhook {
  static final String TOO_LARGE = "The webhook request is larger than the accepted size.";
  private static final Logger LOG = Logger.getLogger(NewsmanWebhook.class);

  private NewsmanWebhook() {}

  /** The handler that lets a call through to the reading of its body. */
  static Handler<RoutingContext> gate(String secret, long maxBytes) {
    long limit = limit(maxBytes);
    // No file uploads: a webhook call is a form or JSON.
    BodyHandler body = BodyHandler.create(false).setBodyLimit(limit);
    return context -> {
      if (secret.isEmpty()) {
        // Without a secret the route is as good as not there.
        answer(context, 404, "Not Found");
        return;
      }
      if (!HttpMethod.POST.equals(context.request().method())) {
        context.response().putHeader("Allow", "POST");
        answer(context, 405, "Method Not Allowed");
        return;
      }
      // From the query string only: a "secret" field of the body does not count.
      String given =
          Webhook.queryParameter(context.request().query(), Webhook.DEFAULT_SECRET_PARAM);
      if (!Webhook.isSecretValid(secret, given)) {
        answer(context, 403, "Forbidden");
        return;
      }
      if (declaredLength(context.request().getHeader("Content-Length")) > limit) {
        answer(context, 413, TOO_LARGE);
        return;
      }
      body.handle(context);
    };
  }

  /** Answers a body that passed the limit while it was read; other failures go on. */
  static void tooLarge(RoutingContext context) {
    if (context.statusCode() == 413 && !context.response().headWritten()) {
      answer(context, 413, TOO_LARGE);
    } else {
      context.next();
    }
  }

  /** The handler that fires the events of a call as CDI events; it runs on a worker thread. */
  static Handler<RoutingContext> events(long maxBytes) {
    return events(maxBytes, NewsmanWebhook::fire);
  }

  /** The handler that gives the events of a call to a function. */
  static Handler<RoutingContext> events(long maxBytes, Consumer<WebhookEvent> target) {
    long limit = limit(maxBytes);
    return context -> {
      Buffer buffer = context.body() == null ? null : context.body().buffer();
      byte[] body = buffer == null ? new byte[0] : buffer.getBytes();
      if (body.length > limit) {
        answer(context, 413, TOO_LARGE);
        return;
      }
      String contentType = context.request().getHeader("Content-Type");
      List<WebhookEvent> events;
      try {
        if (body.length == 0 && isForm(contentType)) {
          // Somebody in front already read the form: the request holds its fields.
          String field = context.request().getFormAttribute(Webhook.FIELD);
          if (field != null && field.getBytes(StandardCharsets.UTF_8).length > limit) {
            answer(context, 413, TOO_LARGE);
            return;
          }
          events =
              Webhook.fromForm(
                  field == null
                      ? Collections.emptyMap()
                      : Collections.singletonMap(Webhook.FIELD, field));
        } else {
          events = Webhook.parse(body, contentType, limit);
        }
      } catch (InvalidArgumentException e) {
        answer(context, 400, e.getMessage());
        return;
      }
      for (WebhookEvent event : events) {
        try {
          target.accept(event);
        } catch (RuntimeException e) {
          // What went wrong stays in the log: the answer goes to whoever called the URL.
          LOG.errorf(e, "An observer of the NewsMAN webhook event \"%s\" failed.", event.type());
          answer(context, 500, "An event could not be handled.");
          return;
        }
      }
      context.response().setStatusCode(200).end();
    };
  }

  /** Fires one event to the observers of the application, inside a request context. */
  private static void fire(WebhookEvent event) {
    ManagedContext request = Arc.container().requestContext();
    boolean started = !request.isActive();
    if (started) {
      request.activate();
    }
    try {
      Arc.container().beanManager().getEvent().select(WebhookEvent.class).fire(event);
    } finally {
      if (started) {
        request.terminate();
      }
    }
  }

  private static long limit(long maxBytes) {
    return maxBytes <= 0 ? Webhook.DEFAULT_MAX_BYTES : maxBytes;
  }

  private static boolean isForm(String contentType) {
    return contentType != null
        && contentType.toLowerCase(Locale.ROOT).contains("application/x-www-form-urlencoded");
  }

  private static long declaredLength(String header) {
    if (header == null) {
      return -1;
    }
    try {
      return Long.parseLong(header.trim());
    } catch (NumberFormatException e) {
      return -1;
    }
  }

  private static void answer(RoutingContext context, int status, String message) {
    HttpServerResponse response = context.response();
    response
        .setStatusCode(status)
        .putHeader("Content-Type", "text/plain; charset=utf-8")
        .putHeader("X-Content-Type-Options", "nosniff")
        .end(message + "\n");
  }
}
