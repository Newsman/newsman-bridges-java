package app.newsman.bridge.springboot;

import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.RateLimiter;
import app.newsman.sdk.Transport;
import app.newsman.sdk.testing.MockApi;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionMessage;
import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ConfigurationCondition;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.util.StringUtils;

/**
 * Makes the NewsMAN client of the application from the settings {@code newsman.*}.
 *
 * <ul>
 *   <li>A {@link NewsmanClient} when {@code newsman.api-key} is set and the application has no
 *       client bean of its own. Without a key nothing is made and nothing fails.
 *   <li>A {@link Transport} bean of the application makes the calls in place of the JDK's HTTP
 *       client; a {@link RateLimiter} bean paces them; every {@link NewsmanClientCustomizer}
 *       bean is applied to the builder.
 *   <li>A {@link RedisRateLimiter} when {@code newsman.rate-limiter.redis.enabled} is true and
 *       the application has a Redis connection.
 *   <li>A {@link NewsmanTracking} bean named {@code newsmanTracking}.
 * </ul>
 */
@AutoConfiguration(
    afterName = {
      "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration",
      "org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration"
    })
@ConditionalOnClass(NewsmanClient.class)
@EnableConfigurationProperties(NewsmanProperties.class)
public final class NewsmanAutoConfiguration {
  /** Makes the configuration; Spring calls it. */
  public NewsmanAutoConfiguration() {}

  /**
   * The client of the application.
   *
   * @param properties the settings of the bridge
   * @param transport the application's own transport, when it has one
   * @param rateLimiter the rate limiter, when there is one
   * @param customizers what the application changes on the builder
   * @return the client
   */
  @Bean
  @ConditionalOnMissingBean
  @Conditional(ClientCondition.class)
  NewsmanClient newsmanClient(
      NewsmanProperties properties,
      ObjectProvider<Transport> transport,
      ObjectProvider<RateLimiter> rateLimiter,
      ObjectProvider<NewsmanClientCustomizer> customizers) {
    Transport given = transport.getIfAvailable();
    NewsmanClient.Builder builder;
    if (properties.hasApiKey() || !(given instanceof MockApi)) {
      builder = properties.clientBuilder();
    } else {
      // A test that put the mock in place needs no key of its own.
      builder = properties.clientBuilder(MockApi.TOKEN);
    }
    if (given != null) {
      builder.transport(given);
    }
    if (given instanceof MockApi) {
      // Tests do not wait between two tries.
      builder.sleeper(duration -> {});
    }
    RateLimiter limiter = rateLimiter.getIfAvailable();
    if (limiter != null) {
      builder.rateLimiter(limiter);
    }
    customizers.orderedStream().forEach(customizer -> customizer.customize(builder));
    return builder.build();
  }

  /**
   * The maker of the tracking script.
   *
   * @param properties the settings of the bridge
   * @return the maker of tracking scripts
   */
  @Bean
  @ConditionalOnMissingBean
  NewsmanTracking newsmanTracking(NewsmanProperties properties) {
    return new NewsmanTracking(properties);
  }

  /** The rate limiter shared through the Redis of the application. */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(StringRedisTemplate.class)
  @ConditionalOnProperty(
      prefix = "newsman.rate-limiter.redis",
      name = "enabled",
      havingValue = "true")
  static class RedisRateLimiterConfiguration {
    @Bean
    @ConditionalOnBean(RedisConnectionFactory.class)
    @ConditionalOnMissingBean(RateLimiter.class)
    RedisRateLimiter newsmanRateLimiter(
        NewsmanProperties properties,
        ObjectProvider<StringRedisTemplate> template,
        RedisConnectionFactory connectionFactory) {
      NewsmanProperties.Redis settings = properties.getRateLimiter().getRedis();
      StringRedisTemplate redis =
          template.getIfUnique(() -> new StringRedisTemplate(connectionFactory));
      return new RedisRateLimiter(
          redis, settings.getShare(), settings.getMaxWait(), settings.getKeyPrefix());
    }
  }

  /**
   * A client is made when a key is set, or when a test put the SDK's mock in place of NewsMAN.
   */
  static final class ClientCondition extends SpringBootCondition
      implements ConfigurationCondition {
    @Override
    public ConfigurationPhase getConfigurationPhase() {
      return ConfigurationPhase.REGISTER_BEAN;
    }

    @Override
    public ConditionOutcome getMatchOutcome(
        ConditionContext context, AnnotatedTypeMetadata metadata) {
      ConditionMessage.Builder message = ConditionMessage.forCondition("NewsMAN client");
      // Only whether it is set: the key must not reach the report.
      if (StringUtils.hasText(context.getEnvironment().getProperty("newsman.api-key"))) {
        return ConditionOutcome.match(message.because("newsman.api-key is set"));
      }
      ConfigurableListableBeanFactory beans = context.getBeanFactory();
      if (beans != null && beans.getBeanNamesForType(MockApi.class, true, false).length > 0) {
        return ConditionOutcome.match(message.because("the mock API of the tests is in place"));
      }
      return ConditionOutcome.noMatch(message.because("newsman.api-key is not set"));
    }
  }
}
