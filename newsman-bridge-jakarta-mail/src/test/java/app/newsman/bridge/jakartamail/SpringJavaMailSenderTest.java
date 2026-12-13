package app.newsman.bridge.jakartamail;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import app.newsman.sdk.testing.MockApi;
import jakarta.mail.Address;
import jakarta.mail.NoSuchProviderException;
import jakarta.mail.SendFailedException;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;

/**
 * Spring's JavaMailSenderImpl sends through the transport when its protocol is "newsman". Spring
 * Framework 6 needs Java 17, so the build leaves this test out on an older JDK.
 */
class SpringJavaMailSenderTest {
  private final MockApi api = new MockApi();

  /** The sender as Spring Boot sets it up from spring.mail.*, with a client on the mock API. */
  private JavaMailSenderImpl sender() {
    Properties props = new Properties();
    props.setProperty("mail.newsman.listid", "12345");
    props.put("mail.newsman.client", api.client());
    JavaMailSenderImpl sender = new JavaMailSenderImpl();
    sender.setProtocol("newsman");
    sender.setHost("mail.example.org");
    sender.setJavaMailProperties(props);
    return sender;
  }

  @Test
  void aSimpleMailMessageGoesThroughNewsman() throws Exception {
    api.reply(
        List.of(
            Support.queued("john@example.org"),
            Support.queued("anna@example.org"),
            Support.queued("hidden@example.org")));
    JavaMailSenderImpl sender = sender();
    SimpleMailMessage mail = new SimpleMailMessage();
    mail.setFrom("shop@example.org");
    mail.setTo("john@example.org");
    mail.setCc("anna@example.org");
    mail.setBcc("hidden@example.org");
    mail.setReplyTo("help@example.org");
    mail.setSubject("Your order");
    mail.setText("Thank you.");

    sender.send(mail);

    assertEquals(1, api.requests().size());
    assertEquals("transactional.messageSendRaw", api.lastRequest().operation());
    assertEquals("12345", String.valueOf(api.lastRequest().param("list_id")));
    assertEquals(
        List.of("john@example.org", "anna@example.org", "hidden@example.org"),
        Support.recipients(api));
    assertFalse(Support.mime(api).contains("hidden@example.org"));
    MimeMessage sent = Support.sent(api, sender.getSession());
    assertEquals("Your order", sent.getSubject());
    assertEquals("help@example.org", sent.getReplyTo()[0].toString());
    assertEquals("Thank you.", sent.getContent());
  }

  @Test
  void aMimeMessageWithHtmlAndAnAttachmentGoesThroughNewsman() throws Exception {
    api.reply(List.of(Support.queued("john@example.org")));
    JavaMailSenderImpl sender = sender();
    MimeMessage message = sender.createMimeMessage();
    MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
    helper.setFrom("shop@example.org", "Magazinul Ștefan");
    helper.setTo("john@example.org");
    helper.setSubject("Factura ta");
    helper.setText("Thank you.", "<p>Thank <b>you</b>.</p>");
    helper.addAttachment("invoice.pdf", new ByteArrayResource(new byte[] {1, 2, 3}));

    sender.send(message);

    assertEquals(List.of("john@example.org"), Support.recipients(api));
    MimeMessage sent = Support.sent(api, sender.getSession());
    assertEquals("Factura ta", sent.getSubject());
    assertEquals("Magazinul Ștefan", ((InternetAddress) sent.getFrom()[0]).getPersonal());
    MimeMultipart mixed = (MimeMultipart) sent.getContent();
    assertEquals("invoice.pdf", mixed.getBodyPart(mixed.getCount() - 1).getFileName());
  }

  @Test
  void theUsernameAndPasswordOfTheSenderAreTheUserIdAndTheApiKey() throws Exception {
    api.reply(List.of(Support.queued("john@example.org")));
    Properties props = new Properties();
    props.setProperty("mail.newsman.listid", "12345");
    JavaMailSenderImpl sender =
        new JavaMailSenderImpl() {
          @Override
          protected Transport getTransport(Session session) throws NoSuchProviderException {
            // The client is made from the settings; only its network is the mock API.
            NewsmanTransport transport = (NewsmanTransport) super.getTransport(session);
            transport.clientSetup(builder -> builder.transport(api).sleeper(duration -> {}));
            return transport;
          }
        };
    sender.setProtocol("newsman");
    sender.setHost("mail.example.org");
    sender.setUsername("7");
    sender.setPassword("s3cretKey9");
    sender.setJavaMailProperties(props);
    SimpleMailMessage mail = new SimpleMailMessage();
    mail.setFrom("shop@example.org");
    mail.setTo("john@example.org");
    mail.setSubject("Your order");
    mail.setText("Thank you.");

    sender.send(mail);

    assertEquals("Bearer 7-s3cretKey9", api.lastRequest().header("Authorization"));
  }

  @Test
  void anAddressNewsmanRefusesIsAMailSendExceptionWithTheListsOfJakartaMail() throws Exception {
    api.reply(
        List.of(
            Support.queued("john@example.org"),
            Support.rejected("gone@example.org", "unsubscribed")));
    JavaMailSenderImpl sender = sender();
    SimpleMailMessage mail = new SimpleMailMessage();
    mail.setFrom("shop@example.org");
    mail.setTo("john@example.org", "gone@example.org");
    mail.setSubject("Your order");
    mail.setText("Thank you.");

    MailSendException failure = assertThrows(MailSendException.class, () -> sender.send(mail));

    assertEquals(1, failure.getFailedMessages().size());
    SendFailedException cause =
        assertInstanceOf(
            SendFailedException.class, failure.getFailedMessages().values().iterator().next());
    assertArrayEquals(
        new Address[] {new InternetAddress("john@example.org")}, cause.getValidSentAddresses());
    assertArrayEquals(
        new Address[] {new InternetAddress("gone@example.org")}, cause.getInvalidAddresses());
  }

  @Test
  void theConnectionTestOfSpringChecksTheSettingsWithoutACall() throws Exception {
    sender().testConnection();
    assertTrue(api.requests().isEmpty());

    Properties props = new Properties();
    props.setProperty("mail.newsman.listid", "12345");
    JavaMailSenderImpl noCredentials = new JavaMailSenderImpl();
    noCredentials.setProtocol("newsman");
    noCredentials.setJavaMailProperties(props);
    SimpleMailMessage mail = new SimpleMailMessage();
    mail.setFrom("shop@example.org");
    mail.setTo("john@example.org");
    mail.setText("Thank you.");

    MailAuthenticationException failure =
        assertThrows(MailAuthenticationException.class, () -> noCredentials.send(mail));
    assertTrue(
        failure.getCause().getMessage().startsWith("The NewsMAN credentials are missing"),
        failure.getCause().getMessage());
  }
}
