package app.newsman.bridge.springboot;

import app.newsman.sdk.webhook.WebhookEvent;
import org.springframework.context.ApplicationEvent;

/**
 * One event of a NewsMAN webhook call (a subscribe, an unsubscribe, a bounce, a spam complaint,
 * a click, ...), published as a Spring application event.
 *
 * <pre>{@code
 * @EventListener
 * void onNewsman(NewsmanWebhookEvent webhook) {
 *   WebhookEvent event = webhook.event();
 *   if (event.shouldStopSending()) {
 *     customers.stopNewsletter(event.email());
 *   }
 * }
 *
 * @EventListener(condition = "#root.event.type() == 'unsub'")
 * void onUnsubscribe(NewsmanWebhookEvent webhook) { ... }
 * }</pre>
 *
 * <p>The listeners run inside the webhook call, one event after another. A listener that throws
 * makes the endpoint answer 500, and NewsMAN sends the call again: a listener must cope with an
 * event it has already seen.
 */
public final class NewsmanWebhookEvent extends ApplicationEvent {
  private static final long serialVersionUID = 1L;

  private final transient WebhookEvent event;

  /**
   * Makes the event.
   *
   * @param source who publishes it: the webhook endpoint
   * @param event the event as the SDK read it
   * @throws IllegalArgumentException when the source or the event is null
   */
  public NewsmanWebhookEvent(Object source, WebhookEvent event) {
    super(source);
    if (event == null) {
      throw new IllegalArgumentException("NewsmanWebhookEvent needs the event of the SDK.");
    }
    this.event = event;
  }

  /**
   * The event as the SDK read it: its type, the email address, the send id, the date and every
   * other field NewsMAN sent.
   *
   * @return the event
   */
  public WebhookEvent event() {
    return event;
  }

  /**
   * The type of the event, one of the constants of the SDK's {@code WebhookEventType}: {@code
   * subscribe}, {@code unsub}, {@code bounce}, {@code spam}, {@code click}, ...
   *
   * @return the type
   */
  public String type() {
    return event.type();
  }

  /** The type of the event. */
  @Override
  public String toString() {
    return "NewsmanWebhookEvent{type: " + event.type() + "}";
  }
}
