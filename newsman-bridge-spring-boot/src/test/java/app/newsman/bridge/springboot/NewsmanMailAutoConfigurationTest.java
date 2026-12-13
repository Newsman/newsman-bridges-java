package app.newsman.bridge.springboot;

import static org.assertj.core.api.Assertions.assertThat;

import app.newsman.sdk.message.TransactionalMailer;
import app.newsman.sdk.testing.MockApi;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.MailSender;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

class NewsmanMailAutoConfigurationTest {
  // Spring Boot's own mail configuration is listed first on purpose: the order must come from
  // the bridge's "before", not from the order of this list.
  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withConfiguration(
              AutoConfigurations.of(
                  BootLine.mailSenderAutoConfiguration(),
                  NewsmanMailAutoConfiguration.class,
                  NewsmanServicesAutoConfiguration.class,
                  NewsmanAutoConfiguration.class))
          .withUserConfiguration(MockTransport.class);

  @Test
  void addingTheBridgeDoesNotChangeWhereTheEmailGoes() {
    runner
        .withPropertyValues(
            "newsman.api-key=1-abc123",
            "newsman.list-id=12345",
            "spring.mail.host=smtp.example.org")
        .run(
            context -> {
              assertThat(context).doesNotHaveBean(NewsmanMailSender.class);
              assertThat(context).hasSingleBean(JavaMailSender.class);
              assertThat(context.getBean(JavaMailSender.class))
                  .isInstanceOf(JavaMailSenderImpl.class);
            });
  }

  @Test
  void turnedOnTheMailSenderOfTheApplicationIsNewsman() {
    runner
        .withPropertyValues(
            "newsman.api-key=1-abc123", "newsman.list-id=12345", "newsman.mail.enabled=true")
        .run(
            context -> {
              assertThat(context).hasSingleBean(JavaMailSender.class);
              JavaMailSender sender = context.getBean(JavaMailSender.class);
              assertThat(sender).isInstanceOf(NewsmanMailSender.class);

              MockApi api = context.getBean(MockApi.class);
              api.reply(List.of(Map.of("email", "john@example.org", "status", "queued")));
              SimpleMailMessage message = new SimpleMailMessage();
              message.setFrom("shop@example.org");
              message.setTo("john@example.org");
              message.setSubject("Your order");
              message.setText("Thank you.");
              sender.send(message);
              assertThat(api.lastRequest().operation()).isEqualTo("transactional.messageSendRaw");
              assertThat(api.lastRequest().param("list_id")).hasToString("12345");
            });
  }

  @Test
  void turnedOnSpringBootsOwnSenderBacksOff() {
    runner
        .withPropertyValues(
            "newsman.api-key=1-abc123",
            "newsman.list-id=12345",
            "newsman.mail.enabled=true",
            "newsman.mail.smtp-account-id=smtp-2",
            "spring.mail.host=smtp.example.org")
        .run(
            context -> {
              assertThat(context).hasSingleBean(MailSender.class);
              assertThat(context).doesNotHaveBean(JavaMailSenderImpl.class);
              NewsmanMailSender sender = context.getBean(NewsmanMailSender.class);
              assertThat(sender.mailer().accountId()).isEqualTo("smtp-2");
            });
  }

  @Test
  void turnedOffByItsSettingItIsNotMade() {
    runner
        .withPropertyValues(
            "newsman.api-key=1-abc123", "newsman.list-id=12345", "newsman.mail.enabled=false")
        .run(context -> assertThat(context).doesNotHaveBean(MailSender.class));
  }

  @Test
  void withoutAListOrAKeyThereIsNoNewsmanSender() {
    runner
        .withPropertyValues("newsman.api-key=1-abc123", "newsman.mail.enabled=true")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).doesNotHaveBean(MailSender.class);
            });
    new ApplicationContextRunner()
        .withConfiguration(
            AutoConfigurations.of(
                NewsmanAutoConfiguration.class,
                NewsmanServicesAutoConfiguration.class,
                NewsmanMailAutoConfiguration.class))
        .withPropertyValues("newsman.list-id=12345", "newsman.mail.enabled=true")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).doesNotHaveBean(MailSender.class);
            });
  }

  @Test
  void aMailSenderOfTheApplicationWins() {
    runner
        .withUserConfiguration(OwnSender.class)
        .withPropertyValues(
            "newsman.api-key=1-abc123", "newsman.list-id=12345", "newsman.mail.enabled=true")
        .run(
            context -> {
              assertThat(context).hasSingleBean(MailSender.class);
              assertThat(context).doesNotHaveBean(NewsmanMailSender.class);
            });
  }

  @Test
  void aMailerOfTheApplicationIsTheOneTheSenderUses() {
    runner
        .withUserConfiguration(OwnMailer.class)
        .withPropertyValues("newsman.api-key=1-abc123", "newsman.mail.enabled=true")
        .run(
            context ->
                assertThat(context.getBean(NewsmanMailSender.class).mailer().listId())
                    .isEqualTo(777L));
  }

  @Test
  void withoutSpringsMailClassesNothingIsMadeAndNothingFails() {
    runner
        .withClassLoader(new FilteredClassLoader("org.springframework.mail", "jakarta.mail"))
        .withPropertyValues(
            "newsman.api-key=1-abc123", "newsman.list-id=12345", "newsman.mail.enabled=true")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).doesNotHaveBean("newsmanMailSender");
              assertThat(context).hasSingleBean(TransactionalMailer.class);
            });
  }

  @Configuration(proxyBeanMethods = false)
  static class MockTransport {
    @Bean
    MockApi mockApi() {
      return new MockApi();
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class OwnSender {
    @Bean
    JavaMailSender ownSender() {
      return new JavaMailSenderImpl();
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class OwnMailer {
    @Bean
    TransactionalMailer ownMailer(app.newsman.sdk.NewsmanClient client) {
      return TransactionalMailer.of(client, 777);
    }
  }
}
