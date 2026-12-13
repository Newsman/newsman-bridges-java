package app.newsman.bridge.quarkus.deployment;

import app.newsman.sdk.webhook.WebhookEvent;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** What an application does with the webhook events: it keeps them, for the tests to read. */
@Singleton
public class WebhookObserver {
  final List<WebhookEvent> events = new CopyOnWriteArrayList<>();
  final List<Boolean> onEventLoop = new CopyOnWriteArrayList<>();

  void onNewsman(@Observes WebhookEvent event) {
    onEventLoop.add(io.vertx.core.Context.isOnEventLoopThread());
    if ("fail@example.org".equals(event.email())) {
      throw new IllegalStateException("The shop could not save the event.");
    }
    events.add(event);
  }
}
