package app.newsman.bridge.springboot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import app.newsman.sdk.ApiException;
import app.newsman.sdk.AuthenticationException;
import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.TransportException;
import app.newsman.sdk.message.SendResult;
import app.newsman.sdk.message.TransactionalMailer;
import app.newsman.sdk.testing.MockApi;
import app.newsman.sdk.testing.RecordedRequest;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.MimeMessageHelper;

class NewsmanMailSenderTest {
  private MockApi api;
  private NewsmanMailSender sender;

  @BeforeEach
  void setUp() {
    api = new MockApi();
    sender = new NewsmanMailSender(TransactionalMailer.of(api.client(), 12345));
  }

  @Test
  void aPlainMessageGoesRawToItsRecipient() throws Exception {
    api.reply(queued("john@example.org"));
    MimeMessage message = sender.createMimeMessage();
    MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
    helper.setFrom("shop@example.org");
    helper.setTo("john@example.org");
    helper.setSubject("Your order");
    helper.setText("Thank you.");

    sender.send(message);

    RecordedRequest request = api.lastRequest();
    assertThat(api.requests()).hasSize(1);
    assertThat(request.operation()).isEqualTo("transactional.messageSendRaw");
    assertThat(request.param("list_id")).hasToString("12345");
    assertThat(request.param("recipients")).isEqualTo(List.of("john@example.org"));
    assertThat(request.params()).doesNotContainKey("account_id");
    MimeMessage sent = parse(request);
    assertThat(sent.getSubject()).isEqualTo("Your order");
    assertThat(sent.getFrom()[0]).hasToString("shop@example.org");
    assertThat(sent.getContent()).isEqualTo("Thank you.");
    assertThat(sent.getSentDate()).isNotNull();
    assertThat(sent.getMessageID()).isNotBlank();
  }

  @Test
  void anHtmlMessageWithAnAttachmentStaysAsTheApplicationMadeIt() throws Exception {
    api.reply(queued("john@example.org"));
    MimeMessage message = sender.createMimeMessage();
    MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
    helper.setFrom("shop@example.org", "The Shop");
    helper.setTo("john@example.org");
    helper.setReplyTo("help@example.org");
    helper.setSubject("Factura dumneavoastră");
    helper.setText("Mulțumim.", "<p>Mulțumim, <b>John</b>.</p>");
    helper.addAttachment(
        "invoice.txt",
        new ByteArrayResource("Invoice 1042: 89.97 EUR".getBytes(StandardCharsets.UTF_8)));

    sender.send(message);

    String mime = (String) api.lastRequest().param("mime_message");
    // What goes over the wire is plain ASCII: the non-ASCII text is encoded.
    assertThat(mime.chars().allMatch(c -> c < 128)).isTrue();
    MimeMessage sent = parse(api.lastRequest());
    assertThat(sent.getSubject()).isEqualTo("Factura dumneavoastră");
    assertThat(sent.getFrom()[0]).hasToString("The Shop <shop@example.org>");
    assertThat(sent.getReplyTo()[0]).hasToString("help@example.org");
    String everything = textOf(sent);
    assertThat(everything).contains("Mulțumim.").contains("<p>Mulțumim, <b>John</b>.</p>");
    assertThat(everything).contains("Invoice 1042: 89.97 EUR");
    assertThat(mime).contains("invoice.txt");
  }

  @Test
  void ccAndBccGetTheMessageAndTheBccLineIsNotSent() throws Exception {
    api.reply(queued("john@example.org", "boss@example.org", "audit@example.org"));
    MimeMessage message = sender.createMimeMessage();
    MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
    helper.setFrom("shop@example.org");
    helper.setTo(new String[] {"John Doe <john@example.org>"});
    helper.setCc("boss@example.org");
    helper.setBcc(new String[] {"audit@example.org", "john@example.org"});
    helper.setSubject("Your order");
    helper.setText("Thank you.");

    sender.send(message);

    RecordedRequest request = api.lastRequest();
    // Plain addresses, each once, in the order To, Cc, Bcc.
    assertThat(request.param("recipients"))
        .isEqualTo(List.of("john@example.org", "boss@example.org", "audit@example.org"));
    String mime = (String) request.param("mime_message");
    assertThat(mime).doesNotContainIgnoringCase("bcc").doesNotContain("audit@example.org");
    assertThat(mime).contains("Cc: boss@example.org").contains("To: John Doe <john@example.org>");
    // The message of the application keeps its Bcc.
    assertThat(message.getHeader("Bcc")).isNotNull();
  }

  @Test
  void aSimpleMailMessageIsTurnedIntoAMimeMessage() throws Exception {
    api.reply(queued("ana@example.org", "boss@example.org"));
    SimpleMailMessage simple = new SimpleMailMessage();
    simple.setFrom("shop@example.org");
    simple.setTo("ana@example.org");
    simple.setCc("boss@example.org");
    simple.setReplyTo("help@example.org");
    simple.setSubject("Bună ziua");
    simple.setText("Comanda a plecat spre dumneavoastră.");

    sender.send(simple);

    RecordedRequest request = api.lastRequest();
    assertThat(request.operation()).isEqualTo("transactional.messageSendRaw");
    assertThat(request.param("recipients"))
        .isEqualTo(List.of("ana@example.org", "boss@example.org"));
    MimeMessage sent = parse(request);
    assertThat(sent.getSubject()).isEqualTo("Bună ziua");
    assertThat(sent.getContent()).isEqualTo("Comanda a plecat spre dumneavoastră.");
    assertThat(sent.getContentType()).containsIgnoringCase("utf-8");
    assertThat(sent.getReplyTo()[0]).hasToString("help@example.org");
  }

  @Test
  void severalMessagesAreSentOneCallEach() {
    api.reply(queued("a@example.org")).reply(queued("b@example.org"));

    sender.send(simple("a@example.org"), simple("b@example.org"));

    assertThat(api.requests()).hasSize(2);
    assertThat(api.requests().get(0).param("recipients")).isEqualTo(List.of("a@example.org"));
    assertThat(api.requests().get(1).param("recipients")).isEqualTo(List.of("b@example.org"));
  }

  @Test
  void theMessagesNewsmanDidNotTakeAreInTheExceptionAndTheOthersAreSent() {
    api.reply(queued("a@example.org"))
        .replyError(123, "Invalid email address 'b@example.org'.")
        .reply(queued("c@example.org"));
    SimpleMailMessage first = simple("a@example.org");
    SimpleMailMessage second = simple("b@example.org");
    SimpleMailMessage third = simple("c@example.org");

    MailSendException failure =
        catchThrowableOfType(MailSendException.class, () -> sender.send(first, second, third));

    assertThat(failure).isNotNull();
    assertThat(api.requests()).hasSize(3);
    assertThat(failure.getFailedMessages()).containsOnlyKeys(second);
    Exception why = failure.getFailedMessages().get(second);
    assertThat(why).isInstanceOf(ApiException.class);
    assertThat(((ApiException) why).code()).isEqualTo(123);
    assertThat(failure).hasMessageContaining("NewsMAN did not take 1 of 3 messages");
    assertThat(failure).hasCause(why);
  }

  @Test
  void anApiErrorIsAMailSendExceptionWithTheMimeMessage() throws Exception {
    api.replyError(108, "List 12345 has been deleted");
    MimeMessage message = mime("john@example.org");

    MailSendException failure =
        catchThrowableOfType(MailSendException.class, () -> sender.send(message));

    assertThat(failure.getFailedMessages()).containsOnlyKeys(message);
    assertThat(failure.getMessageExceptions()[0]).isInstanceOf(ApiException.class);
    assertThat(failure.getMessage()).contains("List 12345 has been deleted");
  }

  @Test
  void aNetworkFailureIsAMailSendException() throws Exception {
    api.fail();
    MimeMessage message = mime("john@example.org");

    MailSendException failure =
        catchThrowableOfType(MailSendException.class, () -> sender.send(message));

    assertThat(failure.getFailedMessages().get(message)).isInstanceOf(TransportException.class);
    // A send is not tried again by itself: NewsMAN may have taken the message.
    assertThat(api.requests()).hasSize(1);
  }

  @Test
  void aWrongKeyIsAMailAuthenticationExceptionAndStopsTheBatch() {
    api.replyErrorStatus(403, 403, "Invalid API Key");

    assertThatThrownBy(() -> sender.send(simple("a@example.org"), simple("b@example.org")))
        .isInstanceOf(MailAuthenticationException.class)
        .hasMessageContaining("NewsMAN refused the API key")
        .hasCauseInstanceOf(AuthenticationException.class)
        .satisfies(e -> assertThat(e.toString()).doesNotContain("testkey"));
    assertThat(api.requests()).hasSize(1);
  }

  @Test
  void aRecipientNewsmanRejectedMakesTheMessageFail() throws Exception {
    api.reply(
        List.of(
            Map.of("email", "john@example.org", "status", "queued", "send_id", "s-1"),
            Map.of("email", "bad@example.org", "status", "rejected", "reason", "blacklisted")));
    MimeMessage message = sender.createMimeMessage();
    MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
    helper.setFrom("shop@example.org");
    helper.setTo(new String[] {"john@example.org", "bad@example.org"});
    helper.setSubject("Hello");
    helper.setText("Hello.");

    MailSendException failure =
        catchThrowableOfType(MailSendException.class, () -> sender.send(message));

    assertThat(failure.getFailedMessages()).containsOnlyKeys(message);
    assertThat(failure.getFailedMessages().get(message))
        .hasMessage("NewsMAN rejected the message for bad@example.org (blacklisted)");
  }

  @Test
  void aMessageWithoutARecipientIsNotSent() throws Exception {
    MimeMessage message = sender.createMimeMessage();
    message.setSubject("Nobody");
    message.setText("Nobody reads this.");

    MailSendException failure =
        catchThrowableOfType(MailSendException.class, () -> sender.send(message));

    assertThat(failure.getFailedMessages().get(message))
        .isInstanceOf(InvalidArgumentException.class)
        .hasMessageContaining("no recipient");
    assertThat(api.requests()).isEmpty();
  }

  @Test
  void aSimpleMessageThatCannotBeTurnedIntoMimeIsAMailParseException() {
    SimpleMailMessage simple = simple("not an address <");

    assertThatThrownBy(() -> sender.send(simple)).isInstanceOf(MailParseException.class);
    assertThat(api.requests()).isEmpty();
  }

  @Test
  void aMessageThatCannotBeWrittenIsAMailParseExceptionInTheFailedMessages() throws Exception {
    MimeMessage message = mime("john@example.org");
    message.setContent(new Object(), "application/x-nothing-writes-this");

    MailSendException failure =
        catchThrowableOfType(MailSendException.class, () -> sender.send(message));

    assertThat(failure.getFailedMessages().get(message)).isInstanceOf(MailParseException.class);
    assertThat(api.requests()).isEmpty();
  }

  @Test
  void theResultsOfOneSendCanBeRead() throws Exception {
    api.reply(
        List.of(
            Map.of("email", "john@example.org", "status", "queued", "send_id", "s-1"),
            Map.of("email", "bad@example.org", "status", "rejected", "reason", "blacklisted")));
    MimeMessage message = sender.createMimeMessage();
    MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
    helper.setFrom("shop@example.org");
    helper.setTo(new String[] {"john@example.org", "bad@example.org"});
    helper.setSubject("Hello");
    helper.setText("Hello.");

    List<SendResult> results = sender.sendForResults(message);

    assertThat(results).hasSize(2);
    assertThat(results.get(0).sendId()).isEqualTo("s-1");
    assertThat(results.get(1).status()).isEqualTo("rejected");
  }

  @Test
  void theResultsOfOneSendReportFailuresAsSpringDoes() throws Exception {
    api.replyErrorStatus(403, 403, "Invalid API Key").replyError(108, "List has been deleted");
    MimeMessage message = mime("john@example.org");

    assertThatThrownBy(() -> sender.sendForResults(message))
        .isInstanceOf(MailAuthenticationException.class);
    assertThatThrownBy(() -> sender.sendForResults(message))
        .isInstanceOf(MailSendException.class)
        .hasMessageContaining("List has been deleted");
  }

  @Test
  void theMessageIdOfTheApplicationStays() throws Exception {
    api.reply(queued("john@example.org"));
    MimeMessage message = mime("john@example.org");
    message.setHeader("Message-ID", "<order-1042@example.org>");

    sender.send(message);

    assertThat(parse(api.lastRequest()).getMessageID()).isEqualTo("<order-1042@example.org>");
  }

  @Test
  void theSmtpAccountOfTheMailerIsSent() throws Exception {
    api.reply(queued("john@example.org"));
    NewsmanMailSender other =
        new NewsmanMailSender(
            TransactionalMailer.of(api.client(), 12345).withSmtpAccount("smtp-2"));

    other.send(mime("john@example.org"));

    assertThat(api.lastRequest().param("account_id")).isEqualTo("smtp-2");
    assertThat(other.mailer().accountId()).isEqualTo("smtp-2");
    assertThat(other.toString()).contains("12345").contains("smtp-2").doesNotContain("testkey");
  }

  @Test
  void rawMimeTextIsReadIntoAMessage() throws Exception {
    InputStream raw =
        new ByteArrayInputStream(
            "To: john@example.org\r\nSubject: Raw\r\n\r\nBody.\r\n"
                .getBytes(StandardCharsets.US_ASCII));

    MimeMessage message = sender.createMimeMessage(raw);

    assertThat(message.getSubject()).isEqualTo("Raw");
    api.reply(queued("john@example.org"));
    sender.send(message);
    assertThat(api.lastRequest().param("recipients")).isEqualTo(List.of("john@example.org"));
  }

  @Test
  void aSenderNeedsAMailer() {
    assertThatThrownBy(() -> new NewsmanMailSender(null))
        .isInstanceOf(InvalidArgumentException.class);
  }

  private MimeMessage mime(String to) throws Exception {
    MimeMessage message = sender.createMimeMessage();
    MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
    helper.setFrom("shop@example.org");
    helper.setTo(to);
    helper.setSubject("Your order");
    helper.setText("Thank you.");
    return message;
  }

  private static SimpleMailMessage simple(String to) {
    SimpleMailMessage simple = new SimpleMailMessage();
    simple.setFrom("shop@example.org");
    simple.setTo(to);
    simple.setSubject("Your order");
    simple.setText("Thank you.");
    return simple;
  }

  private static List<Map<String, String>> queued(String... emails) {
    return java.util.Arrays.stream(emails)
        .map(email -> Map.of("email", email, "status", "queued", "send_id", "send-" + email))
        .toList();
  }

  /** Reads what was sent to NewsMAN back into a message. */
  private static MimeMessage parse(RecordedRequest request) throws Exception {
    String mime = (String) request.param("mime_message");
    return new MimeMessage(
        Session.getInstance(new Properties()),
        new ByteArrayInputStream(mime.getBytes(StandardCharsets.UTF_8)));
  }

  /** The decoded text of every part of a message. */
  private static String textOf(Object content) throws Exception {
    if (content instanceof MimeMessage message) {
      return textOf(message.getContent());
    }
    if (content instanceof MimeMultipart multipart) {
      StringBuilder text = new StringBuilder();
      for (int i = 0; i < multipart.getCount(); i++) {
        text.append(textOf(multipart.getBodyPart(i).getContent())).append('\n');
      }
      return text.toString();
    }
    if (content instanceof InputStream stream) {
      return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
    }
    return String.valueOf(content);
  }
}
