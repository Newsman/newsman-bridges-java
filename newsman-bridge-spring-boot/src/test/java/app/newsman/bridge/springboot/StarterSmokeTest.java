package app.newsman.bridge.springboot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import app.newsman.bridge.springboot.test.NewsmanMockConfiguration;
import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.testing.MockApi;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * The bridge the way an application gets it: found through the imports file, among every other
 * auto-configuration Spring Boot has on the class path, in the order Spring Boot works out.
 */
class StarterSmokeTest {
  @Test
  void aWebApplicationGetsEveryFeatureItTurnedOn() {
    new WebApplicationContextRunner()
        .withUserConfiguration(Application.class, NewsmanMockConfiguration.class, Listener.class)
        .withPropertyValues(
            "newsman.list-id=12345",
            "newsman.mail.enabled=true",
            "spring.mail.host=smtp.example.org",
            "newsman.webhook.enabled=true",
            "newsman.webhook.secret=a-long-random-text",
            "newsman.tracking.remarketing-id=12345-1234-000000000000000000000000-0123456789abcdef")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              MockApi api = context.getBean(MockApi.class);
              assertThat(context).hasSingleBean(NewsmanClient.class);

              // Mail: Spring Boot's own sender backed off though spring.mail.host is set.
              assertThat(context).hasSingleBean(JavaMailSender.class);
              api.reply(List.of(Map.of("email", "john@example.org", "status", "queued")));
              SimpleMailMessage message = new SimpleMailMessage();
              message.setFrom("shop@example.org");
              message.setTo("john@example.org");
              message.setSubject("Your order");
              message.setText("Thank you.");
              context.getBean(JavaMailSender.class).send(message);
              assertThat(api.lastRequest().operation()).isEqualTo("transactional.messageSendRaw");

              // Webhook, through the handler mappings Spring Boot set up.
              MockMvcBuilders.webAppContextSetup(context)
                  .build()
                  .perform(
                      post("/newsman/webhook?secret=a-long-random-text")
                          .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                          .content("newsman_events=%5B%7B%22type%22%3A%22unsub%22%7D%5D"))
                  .andExpect(status().isOk());
              assertThat(context.getBean(Listener.class).types).containsExactly("unsub");

              // Health and tracking.
              assertThat(context.getBean("newsmanHealthIndicator"))
                  .isInstanceOf(BootLine.healthIndicator());
              assertThat(context.getBean("newsmanTracking", NewsmanTracking.class).render())
                  .startsWith("<script>");
            });
  }

  @Test
  void anApplicationThatSetsNothingStartsAsBefore() {
    new ApplicationContextRunner()
        .withUserConfiguration(Application.class)
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).doesNotHaveBean(NewsmanClient.class);
              assertThat(context).doesNotHaveBean(JavaMailSender.class);
              assertThat(context).doesNotHaveBean("newsmanHealthIndicator");
              assertThat(context.getBean(NewsmanTracking.class).render()).isEmpty();
            });
  }

  @Configuration(proxyBeanMethods = false)
  @EnableAutoConfiguration
  static class Application {}

  static class Listener {
    final List<String> types = new ArrayList<>();

    @EventListener
    void onNewsman(NewsmanWebhookEvent webhook) {
      types.add(webhook.type());
    }
  }
}
