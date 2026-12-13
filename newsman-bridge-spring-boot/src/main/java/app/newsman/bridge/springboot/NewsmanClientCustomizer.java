package app.newsman.bridge.springboot;

import app.newsman.sdk.NewsmanClient;

/**
 * Changes the client the bridge makes, before it is built. Every bean of this type is applied,
 * in the order of the beans ({@code @Order}).
 *
 * <pre>{@code
 * @Bean
 * NewsmanClientCustomizer newsmanLogging() {
 *   return builder -> builder.logger(System.getLogger("newsman"));
 * }
 * }</pre>
 */
@FunctionalInterface
public interface NewsmanClientCustomizer {
  /**
   * Changes the builder of the client. The settings of {@code newsman.*} are already on it.
   *
   * @param builder the builder of the client
   */
  void customize(NewsmanClient.Builder builder);
}
