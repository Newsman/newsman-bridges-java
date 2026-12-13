package app.newsman.bridge.micronaut;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import app.newsman.sdk.testing.MockApi;
import io.micronaut.context.ApplicationContext;
import io.micronaut.email.EmailSender;
import io.micronaut.email.TransactionalEmailSender;
import io.micronaut.inject.qualifiers.Qualifiers;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NewsmanEmailConditionsTest {
  @Test
  void theSenderIsOffUnlessMailIsEnabled() {
    try (ApplicationContext context =
        Support.context("newsman.api-key", Support.KEY, "newsman.list-id", "12345")) {
      assertFalse(context.containsBean(NewsmanEmailSender.class));
      assertFalse(context.containsBean(NewsmanEmailComposer.class));
      assertFalse(context.containsBean(TransactionalEmailSender.class));
      assertFalse(context.containsBean(EmailSender.class));
    }
  }

  @Test
  void theSenderNeedsAKey() {
    try (ApplicationContext context =
        Support.context("newsman.mail.enabled", "true", "newsman.list-id", "12345")) {
      assertFalse(context.containsBean(NewsmanEmailSender.class));
    }
  }

  @Test
  void theSenderNeedsAList() {
    try (ApplicationContext context =
        Support.context("newsman.mail.enabled", "true", "newsman.api-key", Support.KEY)) {
      assertFalse(context.containsBean(NewsmanEmailSender.class));
    }
  }

  @Test
  void withMailEnabledAKeyAndAListTheSenderIsThere() {
    try (ApplicationContext context =
        Support.context(
            "newsman.mail.enabled", "true",
            "newsman.api-key", Support.KEY,
            "newsman.list-id", "12345")) {
      assertTrue(context.containsBean(NewsmanEmailSender.class));
      assertTrue(
          context.containsBean(TransactionalEmailSender.class, Qualifiers.byName("newsman")));
      assertEquals("newsman", context.getBean(EmailSender.class).getName());
    }
  }

  @Test
  void theSenderSendsThroughTheSmtpAccountOfTheSettings() {
    MockApi api = new MockApi();
    api.reply(List.of(Map.of("email", "john@example.org", "status", "queued")));
    try (ApplicationContext context =
        Support.context(
            api,
            "newsman.mail.enabled", "true",
            "newsman.api-key", Support.KEY,
            "newsman.list-id", "12345",
            "newsman.mail.smtp-account-id", "acc-9")) {
      context
          .getBean(NewsmanEmailSender.class)
          .send(
              io.micronaut.email.Email.builder()
                  .from("shop@example.org")
                  .to("john@example.org")
                  .subject("Hello")
                  .body("Hello.")
                  .build());

      assertEquals("acc-9", api.lastRequest().param("account_id"));
    }
  }
}
