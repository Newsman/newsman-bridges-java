package app.newsman.bridge.springboot;

import app.newsman.sdk.NewsmanClient;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Adds the health indicator {@code newsman} to an application that has Spring Boot Actuator and
 * a {@link NewsmanClient}. It asks NewsMAN for the lists of the account and keeps the answer for
 * {@code newsman.health.cache} (one minute), so health probes do not use up the rate limit. Its
 * details hold the user id, the endpoint and the number of lists; never the API key. {@code
 * management.health.newsman.enabled=false} turns it off.
 *
 * <p>Spring Boot 4 moved the health classes to another module and package, so there is one
 * indicator class for Spring Boot 3.5 and one for Spring Boot 4; the one whose classes are
 * present is used.
 */
@AutoConfiguration(after = NewsmanAutoConfiguration.class)
@ConditionalOnBean(NewsmanClient.class)
public final class NewsmanHealthAutoConfiguration {
  /** Makes the configuration; Spring calls it. */
  public NewsmanHealthAutoConfiguration() {}

  /** Spring Boot 3.5: the health classes of spring-boot-actuator. */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(
      name = {
        "org.springframework.boot.actuate.health.HealthIndicator",
        "org.springframework.boot.actuate.autoconfigure.health.ConditionalOnEnabledHealthIndicator"
      })
  static class Boot3Configuration {
    @Bean(name = "newsmanHealthIndicator")
    @ConditionalOnMissingBean(name = "newsmanHealthIndicator")
    @org.springframework.boot.actuate.autoconfigure.health.ConditionalOnEnabledHealthIndicator(
        "newsman")
    Boot3HealthIndicator newsmanHealthIndicator(
        NewsmanClient client, NewsmanProperties properties) {
      return new Boot3HealthIndicator(
          new NewsmanHealthCheck(client, properties.getHealth().getCache()));
    }
  }

  /** Spring Boot 4: the health classes of spring-boot-health. */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(
      name = {
        "org.springframework.boot.health.contributor.HealthIndicator",
        "org.springframework.boot.health.autoconfigure.contributor"
            + ".ConditionalOnEnabledHealthIndicator"
      })
  static class Boot4Configuration {
    @Bean(name = "newsmanHealthIndicator")
    @ConditionalOnMissingBean(name = "newsmanHealthIndicator")
    @org.springframework.boot.health.autoconfigure.contributor.ConditionalOnEnabledHealthIndicator(
        "newsman")
    Boot4HealthIndicator newsmanHealthIndicator(
        NewsmanClient client, NewsmanProperties properties) {
      return new Boot4HealthIndicator(
          new NewsmanHealthCheck(client, properties.getHealth().getCache()));
    }
  }
}
