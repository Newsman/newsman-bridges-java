package app.newsman.bridge.quarkus;

import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/**
 * The settings of the bridge that Quarkus reads while it builds the application: what is part of
 * the application. A change needs a new build.
 */
@ConfigMapping(prefix = "quarkus.newsman")
@ConfigRoot(phase = ConfigPhase.BUILD_AND_RUN_TIME_FIXED)
public interface NewsmanBuildTimeConfig {
  /**
   * The webhook route.
   *
   * @return its settings
   */
  Webhook webhook();

  /**
   * The health check.
   *
   * @return its settings
   */
  Health health();

  /** The build-time settings of the webhook route. */
  interface Webhook {
    /**
     * Whether the application answers NewsMAN's webhook calls. It needs the HTTP server of
     * Quarkus ({@code quarkus-vertx-http}, which every REST extension brings).
     *
     * @return true when the route is part of the application
     */
    @WithDefault("false")
    boolean enabled();

    /**
     * The path of the webhook route, under {@code quarkus.http.root-path}.
     *
     * @return the path
     */
    @WithDefault("/newsman/webhook")
    String path();
  }

  /** The build-time settings of the health check. */
  interface Health {
    /**
     * Whether the readiness check {@code newsman} is part of the application, when it has
     * {@code quarkus-smallrye-health}.
     *
     * @return true when the check is published
     */
    @WithDefault("true")
    boolean enabled();
  }
}
