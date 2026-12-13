package app.newsman.bridge.springboot;

import app.newsman.sdk.message.TransactionalMailer;
import jakarta.mail.internet.MimeMessage;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.mail.MailSender;
import org.springframework.mail.javamail.JavaMailSender;

/**
 * Makes the {@link JavaMailSender} of the application send through NewsMAN, when {@code
 * newsman.mail.enabled} is true and there is a {@link TransactionalMailer} (the bridge makes one
 * when {@code newsman.api-key} and {@code newsman.list-id} are set).
 *
 * <p>It is off by default, so adding the bridge never changes where an application's email goes.
 * It runs before Spring Boot's own mail configuration, which then makes no sender of its own. A
 * mail sender bean of the application takes the place of the one made here.
 */
@AutoConfiguration(
    after = NewsmanServicesAutoConfiguration.class,
    beforeName = {
      "org.springframework.boot.autoconfigure.mail.MailSenderAutoConfiguration",
      "org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration"
    })
@ConditionalOnClass({JavaMailSender.class, MimeMessage.class})
@ConditionalOnProperty(prefix = "newsman.mail", name = "enabled", havingValue = "true")
@ConditionalOnBean(TransactionalMailer.class)
public final class NewsmanMailAutoConfiguration {
  /** Makes the configuration; Spring calls it. */
  public NewsmanMailAutoConfiguration() {}

  @Bean
  @ConditionalOnMissingBean(MailSender.class)
  NewsmanMailSender newsmanMailSender(TransactionalMailer mailer) {
    return new NewsmanMailSender(mailer);
  }
}
