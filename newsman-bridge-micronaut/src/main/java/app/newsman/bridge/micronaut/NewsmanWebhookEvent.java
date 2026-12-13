package app.newsman.bridge.micronaut;

import app.newsman.sdk.webhook.WebhookEvent;

/**
 * One event of a NewsMAN webhook call (a subscribe, an unsubscribe, a bounce, a spam complaint,
 * a click, ...), published as a Micronaut application event.
 *
 * <pre>{@code
 * @Singleton
 * class NewsletterListener {
 *   @EventListener
 *   void onNewsman(NewsmanWebhookEvent webhook) {
 *     WebhookEvent event = webhook.event();
 *     if (event.shouldStopSending()) {
 *       customers.stopNewsletter(event.email());
 *     }
 *   }
 * }
 * }</pre>
 *
 * <p>The listeners run inside the webhook call, one event after another. A listener that throws
 * makes the endpoint answer 500, and NewsMAN sends the call again: a listener must cope with an
 * event it has already seen.
 */
public final class NewsmanWebhookEvent {
  private final WebhookEvent event;

  /**
   * Makes the event.
   *
   * @param event the event as the SDK read it
   * @throws IllegalArgumentException when the event is null
   */
  public NewsmanWebhookEvent(WebhookEvent event) {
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
