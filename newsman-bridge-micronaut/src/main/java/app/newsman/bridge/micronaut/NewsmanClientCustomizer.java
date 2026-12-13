package app.newsman.bridge.micronaut;

import app.newsman.sdk.NewsmanClient;

/**
 * Changes the client the bridge makes, before it is built. Every bean of this type is applied,
 * in the order of the beans ({@code @Order}).
 *
 * <pre>{@code
 * @Singleton
 * class NewsmanLogging implements NewsmanClientCustomizer {
 *   @Override
 *   public void customize(NewsmanClient.Builder builder) {
 *     builder.logger(System.getLogger("newsman"));
 *   }
 * }
 * }</pre>
 */
@FunctionalInterface
public interface NewsmanClientCustomizer {
  /**
   * Changes the builder of the client. The settings of {@code newsman.*} and the {@code
   * Transport} and {@code RateLimiter} beans, when there are some, are already on it.
   *
   * @param builder the builder of the client
   */
  void customize(NewsmanClient.Builder builder);
}
