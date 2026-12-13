package app.newsman.bridge.quarkus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.message.Address;
import app.newsman.sdk.message.Email;
import io.quarkus.mailer.Mail;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NewsmanMailerMappingTest {
  private static String base64(String text) {
    return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> list(Object value) {
    return (List<Map<String, Object>>) value;
  }

  @Test
  void aPlainMailBecomesAnEmail() {
    Email email =
        NewsmanMailer.toEmail(
            Mail.withText("john@example.org", "Hello", "Hi John").setFrom("shop@example.org"), "");

    assertEquals("transactional.messageSend", email.operation());
    assertEquals("shop@example.org", email.message().get("from_email"));
    assertEquals("Hello", email.message().get("subject"));
    assertEquals("Hi John", email.message().get("text"));
    assertNull(email.message().get("html"));
    assertEquals(1, email.recipients().size());
    assertEquals("john@example.org", email.recipients().get(0).get("email"));
  }

  @Test
  void theSenderOfTheSettingsIsUsedWhenTheMailNamesNone() {
    Email email =
        NewsmanMailer.toEmail(
            Mail.withText("john@example.org", "Hello", "Hi"), "My Shop <shop@example.org>");

    assertEquals("shop@example.org", email.message().get("from_email"));
    assertEquals("My Shop", email.message().get("from_name"));
  }

  @Test
  void aMailWithoutASenderIsRefused() {
    InvalidArgumentException e =
        assertThrows(
            InvalidArgumentException.class,
            () -> NewsmanMailer.toEmail(Mail.withText("john@example.org", "Hello", "Hi"), ""));
    assertFalse(e.getMessage().isEmpty());
    assertThrows(InvalidArgumentException.class, () -> NewsmanMailer.toEmail(null, ""));
  }

  @Test
  void namesAreReadFromTheAddresses() {
    assertEquals(Address.of("john@example.org"), NewsmanMailer.address(" john@example.org "));
    assertEquals(
        Address.of("john@example.org", "John Doe"),
        NewsmanMailer.address("John Doe <john@example.org>"));
    assertEquals(
        Address.of("john@example.org", "Doe, John"),
        NewsmanMailer.address("\"Doe, John\" <john@example.org>"));
    assertEquals(Address.of("john@example.org"), NewsmanMailer.address("<john@example.org>"));
  }

  @Test
  void oneRecipientKeepsARealCcAndBccStaysHidden() {
    Email email =
        NewsmanMailer.toEmail(
            Mail.withHtml("John <john@example.org>", "Hello", "<p>Hi</p>")
                .setFrom("shop@example.org")
                .addCc("Ana <ana@example.org>")
                .addBcc("audit@example.org")
                .setReplyTo("help@example.org", "second@example.org"),
            "");

    assertEquals(1, email.recipients().size());
    assertEquals("john@example.org", email.recipients().get(0).get("email"));
    assertEquals("John", email.recipients().get(0).get("name"));
    assertEquals("<p>Hi</p>", email.message().get("html"));
    assertEquals("help@example.org", email.message().get("replyto_email"));
    assertTrue(email.message().toString().contains("ana@example.org"), email.message().toString());
    assertTrue(
        email.message().toString().contains("audit@example.org"), email.message().toString());
  }

  @Test
  void severalRecipientsAndCcEachGetACopyOfTheirOwn() {
    Email email =
        NewsmanMailer.toEmail(
            new Mail()
                .setFrom("shop@example.org")
                .addTo("john@example.org", "mary@example.org")
                .addCc("ana@example.org")
                .setSubject("Hello")
                .setText("Hi"),
            "");

    assertEquals(3, email.recipients().size());
    assertEquals("ana@example.org", email.recipients().get(2).get("email"));
  }

  @Test
  void headersAndAttachmentsAreCarried(@TempDir Path dir) throws Exception {
    File file = Files.writeString(dir.resolve("terms.txt"), "the terms").toFile();
    Email email =
        NewsmanMailer.toEmail(
            Mail.withHtml("john@example.org", "Order", "<p><img src=\"cid:logo\"></p>")
                .setFrom("shop@example.org")
                .addHeader("X-Order", "1042")
                .addAttachment("invoice.pdf", "%PDF-1.4".getBytes(StandardCharsets.UTF_8),
                    "application/pdf")
                .addAttachment("terms.txt", file, "text/plain")
                .addInlineAttachment(
                    "logo.png", new byte[] {1, 2, 3}, "image/png", "<logo>"),
            "");

    assertTrue(email.message().toString().contains("X-Order"), email.message().toString());
    List<Map<String, Object>> files = list(email.message().get("attachments"));
    assertEquals(2, files.size());
    assertEquals("invoice.pdf", files.get(0).get("name"));
    assertEquals(base64("%PDF-1.4"), files.get(0).get("content"));
    assertEquals("application/pdf", files.get(0).get("content_type"));
    assertEquals("terms.txt", files.get(1).get("name"));
    assertEquals(base64("the terms"), files.get(1).get("content"));
    List<Map<String, Object>> images = list(email.message().get("images"));
    assertEquals(1, images.size());
    assertEquals("logo", images.get(0).get("cid"));
    assertEquals("logo.png", images.get(0).get("name"));
  }
}
