package app.newsman.bridge.micronaut;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import app.newsman.sdk.ApiException;
import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.TransportException;
import app.newsman.sdk.message.SendResult;
import app.newsman.sdk.testing.MockApi;
import app.newsman.sdk.testing.RecordedRequest;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Property;
import io.micronaut.context.annotation.Requires;
import io.micronaut.email.Attachment;
import io.micronaut.email.BodyType;
import io.micronaut.email.Contact;
import io.micronaut.email.Email;
import io.micronaut.email.EmailException;
import io.micronaut.email.EmailSender;
import io.micronaut.email.TransactionalEmailSender;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.inject.Singleton;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

@MicronautTest(startApplication = false)
@Property(name = "spec.name", value = "email")
@Property(name = "newsman.api-key", value = Support.KEY)
@Property(name = "newsman.list-id", value = "12345")
@Property(name = "newsman.mail.enabled", value = "true")
class NewsmanEmailSenderTest {
  @Inject MockApi api;

  @Inject EmailSender<?, ?> emailSender;

  @Inject
  @Named("newsman")
  TransactionalEmailSender<app.newsman.sdk.message.Email.Builder, List<SendResult>> sender;

  @Inject ApplicationContext context;

  @BeforeEach
  void forgetTheCallsOfTheTestBefore() {
    api.reset();
  }

  private static List<Map<String, Object>> queued(String... addresses) {
    return java.util.Arrays.stream(addresses)
        .map(a -> Map.<String, Object>of("email", a, "status", "queued", "send_id", "id-" + a))
        .toList();
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> message(RecordedRequest request) {
    return (Map<String, Object>) request.param("message");
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> recipients(RecordedRequest request) {
    return (List<Map<String, Object>>) request.param("recipients");
  }

  @Test
  void theSenderOfMicronautEmailIsTheOneNamedNewsman() {
    assertEquals("newsman", emailSender.getName());
    assertEquals("newsman", sender.getName());
    assertInstanceOf(NewsmanEmailSender.class, sender);
    assertSame(sender, context.getBean(NewsmanEmailSender.class));
  }

  @Test
  void aPlainEmailIsSentThroughTheListOfTheSettings() {
    api.reply(queued("john@example.org"));

    Object answer =
        emailSender.send(
            Email.builder()
                .from("shop@example.org")
                .to("john@example.org")
                .subject("Your order")
                .body("Thank you."));

    RecordedRequest request = api.lastRequest();
    assertEquals("transactional.messageSend", request.operation());
    assertEquals(12345L, ((Number) request.param("list_id")).longValue());
    assertNull(request.param("account_id"));
    Map<String, Object> message = message(request);
    assertEquals("shop@example.org", message.get("from_email"));
    assertEquals("Your order", message.get("subject"));
    assertEquals("Thank you.", message.get("text"));
    assertFalse(message.containsKey("html"));
    assertEquals(1, recipients(request).size());
    assertEquals("john@example.org", recipients(request).get(0).get("email"));

    List<?> results = assertInstanceOf(List.class, answer);
    SendResult result = assertInstanceOf(SendResult.class, results.get(0));
    assertEquals("john@example.org", result.email());
    assertEquals("queued", result.status());
    assertEquals("id-john@example.org", result.sendId());
  }

  @Test
  void theNamesOfTheSenderAndTheRecipientAreSent() {
    api.reply(queued("john@example.org"));

    sender.send(
        Email.builder()
            .from(new Contact("shop@example.org", "My Shop"))
            .to(new Contact("john@example.org", "John"))
            .subject("Your order")
            .body("Thank you.")
            .build());

    assertEquals("My Shop", message(api.lastRequest()).get("from_name"));
    assertEquals("John", recipients(api.lastRequest()).get(0).get("name"));
  }

  @Test
  void anHtmlEmailWithATextPartAndAnAttachmentIsSentWhole() {
    api.reply(queued("john@example.org"));
    byte[] pdf = "%PDF-1.7 invoice".getBytes(StandardCharsets.UTF_8);

    sender.send(
        Email.builder()
            .from("shop@example.org")
            .to("john@example.org")
            .subject("Your invoice")
            .body("<p>Thank you.</p>", "Thank you.")
            .attachment(
                Attachment.builder()
                    .filename("invoice.pdf")
                    .contentType("application/pdf")
                    .content(pdf)
                    .build())
            .build());

    Map<String, Object> message = message(api.lastRequest());
    assertEquals("<p>Thank you.</p>", message.get("html"));
    assertEquals("Thank you.", message.get("text"));
    List<?> files = assertInstanceOf(List.class, message.get("attachments"));
    Map<?, ?> file = assertInstanceOf(Map.class, files.get(0));
    assertEquals("invoice.pdf", file.get("name"));
    assertEquals("application/pdf", file.get("content_type"));
    assertEquals(Base64.getEncoder().encodeToString(pdf), file.get("content"));
    assertFalse(message.containsKey("images"));
  }

  @Test
  void anHtmlBodyAloneIsSentAsHtml() {
    api.reply(queued("john@example.org"));

    sender.send(
        Email.builder()
            .from("shop@example.org")
            .to("john@example.org")
            .subject("Hello")
            .body("<p>Hello.</p>", BodyType.HTML)
            .build());

    assertEquals("<p>Hello.</p>", message(api.lastRequest()).get("html"));
    assertFalse(message(api.lastRequest()).containsKey("text"));
  }

  @Test
  void anInlineAttachmentWithAContentIdIsAnImageOfTheBody() {
    api.reply(queued("john@example.org"));
    byte[] png = {(byte) 0x89, 'P', 'N', 'G'};

    sender.send(
        Email.builder()
            .from("shop@example.org")
            .to("john@example.org")
            .subject("Hello")
            .body("<p><img src=\"cid:logo\"></p>", BodyType.HTML)
            .attachment(
                Attachment.builder()
                    .filename("logo.png")
                    .contentType("image/png")
                    .content(png)
                    .id("<logo>")
                    .disposition("inline")
                    .build())
            .build());

    Map<String, Object> message = message(api.lastRequest());
    List<?> images = assertInstanceOf(List.class, message.get("images"));
    Map<?, ?> image = assertInstanceOf(Map.class, images.get(0));
    assertEquals("logo", image.get("cid"));
    assertEquals("logo.png", image.get("name"));
    assertEquals("image/png", image.get("content_type"));
    assertFalse(message.containsKey("attachments"));
  }

  @Test
  void ccBccAndReplyToOfOneRecipientAreSentAsSuch() {
    api.reply(queued("john@example.org"));

    sender.send(
        Email.builder()
            .from("shop@example.org")
            .to("john@example.org")
            .cc(new Contact("boss@example.org", "The Boss"))
            .bcc("archive@example.org")
            .replyTo("first@example.org")
            .replyTo(new Contact("help@example.org", "Help Desk"))
            .subject("Your order")
            .body("Thank you.")
            .build());

    RecordedRequest request = api.lastRequest();
    Map<String, Object> message = message(request);
    assertEquals(1, recipients(request).size());
    List<?> cc = assertInstanceOf(List.class, message.get("cc"));
    assertEquals(Map.of("email", "boss@example.org", "name", "The Boss"), cc.get(0));
    assertEquals(List.of("archive@example.org"), message.get("bcc"));
    // NewsMAN takes one Reply-To address: the last one.
    assertEquals("help@example.org", message.get("replyto_email"));
    assertEquals("Help Desk", message.get("replyto_name"));
  }

  @Test
  void withSeveralRecipientsThePeopleInCcAreRecipientsToo() {
    api.reply(queued("john@example.org", "mary@example.org", "boss@example.org"));

    List<SendResult> results =
        sender.send(
            Email.builder()
                .from("shop@example.org")
                .to("john@example.org")
                .to("mary@example.org")
                .cc("boss@example.org")
                .subject("Your order")
                .body("Thank you.")
                .build());

    RecordedRequest request = api.lastRequest();
    assertEquals(
        List.of("john@example.org", "mary@example.org", "boss@example.org"),
        recipients(request).stream().map(r -> r.get("email")).toList());
    assertFalse(message(request).containsKey("cc"));
    assertEquals(3, results.size());
  }

  @Test
  void anEmailWithHiddenRecipientsOnlyIsSentToEachOfThem() {
    api.reply(queued("a@example.org", "b@example.org"));

    sender.send(
        Email.builder()
            .from("shop@example.org")
            .bcc("a@example.org")
            .bcc("b@example.org")
            .subject("News")
            .body("Hello.")
            .build());

    RecordedRequest request = api.lastRequest();
    assertEquals(
        List.of("a@example.org", "b@example.org"),
        recipients(request).stream().map(r -> r.get("email")).toList());
    assertFalse(message(request).containsKey("bcc"));
  }

  @Test
  void theRequestCanBeChangedBeforeItIsSent() {
    api.reply(queued("john@example.org"));

    sender.send(
        Email.builder()
            .from("shop@example.org")
            .to("john@example.org")
            .subject("Hello {{name}}")
            .body("Hello.")
            .build(),
        request -> request.param("name", "John").header("X-Order", "1042"));

    assertEquals(Map.of("name", "John"), api.lastRequest().param("params"));
    assertTrue(message(api.lastRequest()).containsKey("headers"));
  }

  @Test
  void aRejectedRecipientIsInTheResultsNotAnException() {
    api.reply(
        List.of(
            Map.of("email", "gone@example.org", "status", "rejected", "reason", "unsubscribed")));

    List<SendResult> results =
        sender.send(
            Email.builder()
                .from("shop@example.org")
                .to("gone@example.org")
                .subject("Hello")
                .body("Hello.")
                .build());

    assertEquals("rejected", results.get(0).status());
    assertEquals("unsubscribed", results.get(0).reason());
  }

  @Test
  void anErrorOfTheApiIsAnEmailException() {
    api.replyError(400, "The list does not exist.");

    EmailException failure =
        assertThrows(
            EmailException.class,
            () ->
                emailSender.send(
                    Email.builder()
                        .from("shop@example.org")
                        .to("john@example.org")
                        .subject("Hello")
                        .body("Hello.")));

    assertInstanceOf(ApiException.class, failure.getCause());
    assertFalse(failure.getMessage().contains("testkey"), failure.getMessage());
  }

  @Test
  void aNetworkFailureIsAnEmailExceptionAndTheSendIsNotRepeated() {
    api.fail();

    EmailException failure =
        assertThrows(
            EmailException.class,
            () ->
                sender.send(
                    Email.builder()
                        .from("shop@example.org")
                        .to("john@example.org")
                        .subject("Hello")
                        .body("Hello.")
                        .build()));

    assertInstanceOf(TransportException.class, failure.getCause());
    // A send is a write: it is not tried again after the request left.
    assertEquals(1, api.requests().size());
  }

  @Test
  void anEmailNewsmanCannotTakeIsAnEmailExceptionAndNothingIsSent() {
    EmailException failure =
        assertThrows(
            EmailException.class,
            () ->
                sender.send(
                    Email.builder()
                        .from("shop@example.org")
                        .to("not an address")
                        .subject("Hello")
                        .body("Hello.")
                        .build()));

    assertInstanceOf(InvalidArgumentException.class, failure.getCause());
    assertTrue(api.requests().isEmpty());
  }

  @Test
  void theAsyncSendGivesTheSameResults() {
    api.reply(queued("john@example.org"));

    List<SendResult> results =
        Mono.from(
                ((NewsmanEmailSender) sender)
                    .sendAsync(
                        Email.builder()
                            .from("shop@example.org")
                            .to("john@example.org")
                            .subject("Hello")
                            .body("Hello.")
                            .build()))
            .block();

    assertEquals("queued", results.get(0).status());
    assertEquals("transactional.messageSend", api.lastRequest().operation());
  }

  @Test
  void theSenderDoesNotShowTheKey() {
    assertFalse(sender.toString().contains("testkey"), sender.toString());
    assertTrue(sender.toString().contains("12345"), sender.toString());
  }

  /** What a test of an application declares: the mock as the transport of the client. */
  @Factory
  @Requires(property = "spec.name", value = "email")
  static final class MockBeans {
    @Singleton
    MockApi mockApi() {
      return new MockApi();
    }
  }
}
