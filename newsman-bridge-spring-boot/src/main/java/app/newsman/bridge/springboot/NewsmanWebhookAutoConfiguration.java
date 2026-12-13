package app.newsman.bridge.springboot;

import jakarta.servlet.Servlet;
import java.util.Map;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.handler.SimpleUrlHandlerMapping;

/**
 * Mounts the webhook endpoint of a Spring MVC application at {@code newsman.webhook.path}
 * (default {@code /newsman/webhook}), when {@code newsman.webhook.enabled} is true and {@code
 * newsman.webhook.secret} is set. Each event of a call is published as a {@link
 * NewsmanWebhookEvent}.
 *
 * <p>Without a secret the endpoint is not mounted: NewsMAN does not sign its calls, the secret
 * in the URL is what proves where a call comes from. WebFlux applications are not covered.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass({Servlet.class, DispatcherServlet.class})
@ConditionalOnProperty(prefix = "newsman.webhook", name = "enabled", havingValue = "true")
@Conditional(TextPropertyCondition.WebhookSecret.class)
@EnableConfigurationProperties(NewsmanProperties.class)
public final class NewsmanWebhookAutoConfiguration {
  /** Makes the configuration; Spring calls it. */
  public NewsmanWebhookAutoConfiguration() {}

  @Bean
  @ConditionalOnMissingBean
  NewsmanWebhookEndpoint newsmanWebhookEndpoint(
      NewsmanProperties properties, ApplicationEventPublisher publisher) {
    NewsmanProperties.Webhook settings = properties.getWebhook();
    return new NewsmanWebhookEndpoint(
        NewsmanProperties.text(settings.getSecret()), settings.getMaxBytes(), publisher);
  }

  // Asked before the controllers of the application (order 0), so the path is the bridge's.
  @Bean
  SimpleUrlHandlerMapping newsmanWebhookHandlerMapping(
      NewsmanProperties properties, NewsmanWebhookEndpoint endpoint) {
    String path = NewsmanProperties.text(properties.getWebhook().getPath());
    if (path.isEmpty()) {
      path = "/newsman/webhook";
    } else if (!path.startsWith("/")) {
      path = "/" + path;
    }
    return new SimpleUrlHandlerMapping(Map.of(path, endpoint), -1);
  }
}
