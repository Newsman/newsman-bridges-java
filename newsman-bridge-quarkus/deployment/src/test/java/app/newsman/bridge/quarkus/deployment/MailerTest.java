package app.newsman.bridge.quarkus.deployment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import app.newsman.bridge.quarkus.NewsmanMailer;
import app.newsman.sdk.ApiException;
import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.message.SendResult;
import app.newsman.sdk.testing.MockApi;
import io.quarkus.mailer.Mail;
import io.quarkus.mailer.Mailer;
import io.quarkus.mailer.MockMailbox;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.inject.Inject;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class MailerTest {
  @RegisterExtension
  static final QuarkusExtensionTest APP =
      TestApp.with(MockTransport.class)
          .overrideConfigKey("quarkus.newsman.api-key", "7-abcdef")
          .overrideConfigKey("quarkus.newsman.list-id", "12345")
          .overrideConfigKey("quarkus.newsman.mail.smtp-account-id", "acc1")
          .overrideConfigKey("quarkus.mailer.from", "My Shop <shop@example.org>");

  @Inject MockApi api;
  @Inject NewsmanMailer mailer;
  @Inject Mailer quarkusMailer;
  @Inject MockMailbox mailbox;

  @BeforeEach
  void emptyTheMock() {
    api.reset();
    mailbox.clear();
  }

  private static Map<String, Object> queued(String email, String sendId) {
    return Map.of("email", email, "status", "queued", "send_id", sendId);
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> message() {
    return (Map<String, Object>) api.lastRequest().param("message");
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> list(Object value) {
    return (List<Map<String, Object>>) value;
  }

  @Test
  void aPlainMailIsSentThroughNewsman() {
    api.reply(List.of(queued("john@example.org", "s1")));

    List<SendResult> results =
        mailer.send(
            Mail.withText("john@example.org", "Hello", "Hi John").setFrom("orders@example.org"));

    assertEquals(1, results.size());
    assertEquals("john@example.org", results.get(0).email());
    assertEquals("queued", results.get(0).status());
    assertEquals("s1", results.get(0).sendId());
    assertEquals("transactional.messageSend", api.lastRequest().operation());
    assertEquals("12345", String.valueOf(api.lastRequest().param("list_id")));
    assertEquals("acc1", api.lastRequest().param("account_id"));
    assertEquals("orders@example.org", message().get("from_email"));
    assertEquals("Hello", message().get("subject"));
    assertEquals("Hi John", message().get("text"));
    assertNull(message().get("html"));
    assertEquals(
        "john@example.org", list(api.lastRequest().param("recipients")).get(0).get("email"));
  }

  @Test
  void theSenderOfTheQuarkusMailerSettingsIsTheDefault() {
    api.reply(List.of(queued("john@example.org", "s1")));

    mailer.send(Mail.withText("john@example.org", "Hello", "Hi"));

    assertEquals("shop@example.org", message().get("from_email"));
    assertEquals("My Shop", message().get("from_name"));
  }

  @Test
  void htmlAndAnAttachmentAreSent() {
    api.reply(List.of(queued("john@example.org", "s1")));

    mailer.send(
        Mail.withHtml("john@example.org", "Your order", "<p>Thank you.</p>")
            .setText("Thank you.")
            .addHeader("X-Order", "1042")
            .addAttachment(
                "invoice.pdf", "%PDF-1.4".getBytes(StandardCharsets.UTF_8), "application/pdf")
            .addInlineAttachment("logo.png", new byte[] {1, 2, 3}, "image/png", "<logo>"));

    assertEquals("<p>Thank you.</p>", message().get("html"));
    assertEquals("Thank you.", message().get("text"));
    List<Map<String, Object>> files = list(message().get("attachments"));
    assertEquals(1, files.size());
    assertEquals("invoice.pdf", files.get(0).get("name"));
    assertEquals("application/pdf", files.get(0).get("content_type"));
    assertEquals(
        Base64.getEncoder().encodeToString("%PDF-1.4".getBytes(StandardCharsets.UTF_8)),
        files.get(0).get("content"));
    List<Map<String, Object>> images = list(message().get("images"));
    assertEquals("logo", images.get(0).get("cid"));
    assertTrue(String.valueOf(message().get("headers")).contains("X-Order"));
  }

  @Test
  void ccBccAndReplyToAreSent() {
    api.reply(List.of(queued("john@example.org", "s1"), queued("ana@example.org", "s2")));

    List<SendResult> results =
        mailer.send(
            Mail.withText("John <john@example.org>", "Hello", "Hi")
                .addCc("ana@example.org")
                .addBcc("audit@example.org")
                .setReplyTo("help@example.org"));

    assertEquals(2, results.size());
    assertEquals(1, list(api.lastRequest().param("recipients")).size());
    assertEquals("John", list(api.lastRequest().param("recipients")).get(0).get("name"));
    assertEquals("ana@example.org", list(message().get("cc")).get(0).get("email"));
    assertEquals(List.of("audit@example.org"), message().get("bcc"));
    assertEquals("help@example.org", message().get("replyto_email"));
  }

  @Test
  void severalMailsAreSentOneAfterAnother() {
    api.reply(List.of(queued("john@example.org", "s1")));
    api.reply(List.of(queued("mary@example.org", "s2")));

    List<SendResult> results =
        mailer.send(
            Mail.withText("john@example.org", "Hello", "Hi"),
            Mail.withText("mary@example.org", "Hello", "Hi"));

    assertEquals(2, results.size());
    assertEquals("s2", results.get(1).sendId());
    assertEquals(2, api.requests().size());
  }

  @Test
  void aRecipientNewsmanRefusedIsToldInTheResult() {
    api.reply(
        List.of(Map.of("email", "john@example.org", "status", "rejected", "reason", "blocked")));

    List<SendResult> results = mailer.send(Mail.withText("john@example.org", "Hello", "Hi"));

    assertEquals("rejected", results.get(0).status());
    assertEquals("blocked", results.get(0).reason());
  }

  @Test
  void aFailedCallIsAnExceptionOfTheSdkAndIsNotTriedAgain() {
    api.replyErrorStatus(500, 500, "Internal error");

    ApiException e =
        assertThrows(
            ApiException.class,
            () -> mailer.send(Mail.withText("john@example.org", "Hello", "Hi")));

    assertEquals(500, e.code());
    assertFalse(e.getMessage().contains("abcdef"));
    assertEquals(1, api.requests().size());
  }

  @Test
  void aMailThatCannotBeSentIsRefusedBeforeAnyCall() {
    assertThrows(
        InvalidArgumentException.class,
        () -> mailer.send(new Mail().setFrom("shop@example.org").setSubject("No recipient")));

    assertEquals(0, api.requests().size());
  }

  @Test
  void theAsyncVariantSendsOnAWorkerThread() {
    api.replyWith(
        request -> {
          assertFalse(io.vertx.core.Context.isOnEventLoopThread());
          return List.of(queued("john@example.org", Thread.currentThread().getName()));
        });

    List<SendResult> results =
        mailer
            .sendAsync(Mail.withText("john@example.org", "Hello", "Hi"))
            .await()
            .atMost(Duration.ofSeconds(5));

    assertEquals(1, results.size());
    assertNotNull(results.get(0).sendId());
    assertEquals(1, api.requests().size());
  }

  @Test
  void theMailerOfQuarkusIsNotReplaced() {
    quarkusMailer.send(Mail.withText("john@example.org", "Through SMTP", "Hi"));

    assertEquals(1, mailbox.getTotalMessagesSent());
    assertEquals(0, api.requests().size());
  }
}
