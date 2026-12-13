package app.newsman.bridge.quarkus;

import app.newsman.sdk.NewsmanClient;

/**
 * Changes the client the bridge makes, before it is built. Every CDI bean of this type is
 * applied.
 *
 * <pre>{@code
 * @Singleton
 * public class NewsmanLogging implements NewsmanClientCustomizer {
 *   public void customize(NewsmanClient.Builder builder) {
 *     builder.logger(System.getLogger("newsman"));
 *   }
 * }
 * }</pre>
 */
@FunctionalInterface
public interface NewsmanClientCustomizer {
  /**
   * Changes the builder of the client. The settings of {@code quarkus.newsman.*} are already on
   * it.
   *
   * @param builder the builder of the client
   */
  void customize(NewsmanClient.Builder builder);
}
