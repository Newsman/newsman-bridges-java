package app.newsman.bridge.quarkus;

import io.quarkus.runtime.RuntimeValue;
import io.quarkus.runtime.annotations.Recorder;
import io.vertx.core.Handler;
import io.vertx.ext.web.Route;
import io.vertx.ext.web.RoutingContext;
import java.util.function.Consumer;

/** Makes the handlers of the webhook route; the deployment module of the bridge calls it. */
// Quarkus 4 prefers its ServiceRegistrar, which Quarkus 3 does not have; a recorder works on both.
@SuppressWarnings("deprecation")
@Recorder
public class NewsmanWebhookRecorder {
  private final RuntimeValue<NewsmanConfig> config;

  /**
   * Makes the recorder; Quarkus calls it.
   *
   * @param config the settings of the bridge
   */
  public NewsmanWebhookRecorder(RuntimeValue<NewsmanConfig> config) {
    this.config = config;
  }

  /**
   * The first handler of the route: it checks the method, the secret and the declared size, then
   * reads the body, up to {@code quarkus.newsman.webhook.max-bytes}.
   *
   * @return the handler
   */
  public Handler<RoutingContext> gate() {
    NewsmanConfig.Webhook settings = config.getValue().webhook();
    return NewsmanWebhook.gate(Texts.of(settings.secret()), settings.maxBytes());
  }

  /**
   * Makes the route answer in the words of the bridge when the body turns out to be too large
   * while it is read.
   *
   * @return what is done with the route
   */
  public Consumer<Route> tooLarge() {
    return route -> route.failureHandler(NewsmanWebhook::tooLarge);
  }

  /**
   * The second handler of the route, for a worker thread: it reads the events of the body and
   * fires each as a CDI event.
   *
   * @return the handler
   */
  public Handler<RoutingContext> events() {
    return NewsmanWebhook.events(config.getValue().webhook().maxBytes());
  }
}
