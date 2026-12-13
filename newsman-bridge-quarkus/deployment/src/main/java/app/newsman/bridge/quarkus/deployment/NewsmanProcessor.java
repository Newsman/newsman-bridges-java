package app.newsman.bridge.quarkus.deployment;

import app.newsman.bridge.quarkus.NewsmanBuildTimeConfig;
import app.newsman.bridge.quarkus.NewsmanProducers;
import app.newsman.bridge.quarkus.NewsmanWebhookRecorder;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.bootstrap.classloading.QuarkusClassLoader;
import io.quarkus.deployment.Capabilities;
import io.quarkus.deployment.Capability;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.ExecutionTime;
import io.quarkus.deployment.annotations.Record;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.nativeimage.NativeImageResourceBuildItem;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.smallrye.health.deployment.spi.HealthBuildItem;
import io.quarkus.vertx.http.deployment.spi.RouteBuildItem;
import java.util.function.BooleanSupplier;

/** The build steps of the NewsMAN extension. Quarkus calls them while it builds an application. */
public class NewsmanProcessor {
  /** The name of the feature, as Quarkus lists it at start. */
  public static final String FEATURE = "newsman";

  // By name: these classes need an extension the application may not have.
  private static final String MAILER = "app.newsman.bridge.quarkus.NewsmanMailer";
  private static final String HEALTH_CHECK = "app.newsman.bridge.quarkus.NewsmanHealthCheck";

  // Before the routes of the application, so that the path is the bridge's.
  private static final int GATE_ORDER = 1000;

  /** Makes the processor; Quarkus calls it. */
  public NewsmanProcessor() {}

  /**
   * Names the feature.
   *
   * @return the feature
   */
  @BuildStep
  public FeatureBuildItem feature() {
    return new FeatureBuildItem(FEATURE);
  }

  /**
   * Registers the producer of the client, the services and the tracking script. The beans stay
   * in the application even when nothing injects them, for a lookup by hand.
   *
   * @return the beans
   */
  @BuildStep
  public AdditionalBeanBuildItem beans() {
    return AdditionalBeanBuildItem.unremovableOf(NewsmanProducers.class);
  }

  /**
   * Registers the mailer for Quarkus {@code Mail} objects, when the application has {@code
   * quarkus-mailer}.
   *
   * @return the bean
   */
  @BuildStep(onlyIf = MailerPresent.class)
  public AdditionalBeanBuildItem mailer() {
    return AdditionalBeanBuildItem.unremovableOf(MAILER);
  }

  /**
   * Publishes the readiness check {@code newsman}, unless {@code
   * quarkus.newsman.health.enabled} is false. Nothing happens in an application without {@code
   * quarkus-smallrye-health}.
   *
   * @param config the build-time settings of the bridge
   * @return the health check
   */
  @BuildStep
  public HealthBuildItem health(NewsmanBuildTimeConfig config) {
    return new HealthBuildItem(HEALTH_CHECK, config.health().enabled());
  }

  /**
   * Keeps the resource the SDK reads its operation reference from in a native image.
   *
   * @return the resource
   */
  @BuildStep
  public NativeImageResourceBuildItem nativeResources() {
    return new NativeImageResourceBuildItem("app/newsman/sdk/reference/docs.json");
  }

  /**
   * Mounts the webhook route at {@code quarkus.newsman.webhook.path} when {@code
   * quarkus.newsman.webhook.enabled} is true: a first handler that checks the call and reads
   * its body, then one on a worker thread that fires the events.
   *
   * @param config the build-time settings of the bridge
   * @param capabilities what the application has
   * @param recorder makes the handlers
   * @param routes takes the routes
   * @throws ConfigurationException when the application has no HTTP server
   */
  // Quarkus 4 prefers its ServiceRegistrar, which Quarkus 3 does not have; a recorder works on
  // both.
  @SuppressWarnings("deprecation")
  @BuildStep(onlyIf = WebhookEnabled.class)
  @Record(ExecutionTime.RUNTIME_INIT)
  public void webhook(
      NewsmanBuildTimeConfig config,
      Capabilities capabilities,
      NewsmanWebhookRecorder recorder,
      BuildProducer<RouteBuildItem> routes) {
    if (!capabilities.isPresent(Capability.VERTX_HTTP)) {
      throw new ConfigurationException(
          "quarkus.newsman.webhook.enabled needs the HTTP server of Quarkus: add"
              + " quarkus-vertx-http or a REST extension to the application.");
    }
    String path = config.webhook().path();
    routes.produce(
        RouteBuildItem.newApplicationRoute(path)
            .withOrder(GATE_ORDER)
            .withRouteCustomizer(recorder.tooLarge())
            .withRequestHandler(recorder.gate())
            .build());
    routes.produce(
        RouteBuildItem.newApplicationRoute(path)
            .withOrder(GATE_ORDER + 1)
            .withRequestHandler(recorder.events())
            .asBlockingRoute()
            .build());
  }

  /** Tells whether the application has the Quarkus mailer. */
  static final class MailerPresent implements BooleanSupplier {
    @Override
    public boolean getAsBoolean() {
      return QuarkusClassLoader.isClassPresentAtRuntime("io.quarkus.mailer.Mail");
    }
  }

  /** Tells whether the webhook route is turned on. */
  static final class WebhookEnabled implements BooleanSupplier {
    private final NewsmanBuildTimeConfig config;

    WebhookEnabled(NewsmanBuildTimeConfig config) {
      this.config = config;
    }

    @Override
    public boolean getAsBoolean() {
      return config.webhook().enabled();
    }
  }
}
