package app.newsman.bridge.jakartamail;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import app.newsman.sdk.ApiException;
import app.newsman.sdk.AuthenticationException;
import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.TransportException;
import app.newsman.sdk.testing.MockApi;
import jakarta.activation.DataHandler;
import jakarta.mail.Address;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.BodyPart;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Part;
import jakarta.mail.SendFailedException;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.event.TransportEvent;
import jakarta.mail.event.TransportListener;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.util.ByteArrayDataSource;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class NewsmanTransportSendTest {
  private final MockApi api = new MockApi();
  private final Session session = Support.session(api);

  private final List<Transport> opened = new ArrayList<>();

  private NewsmanTransport connected() throws MessagingException {
    NewsmanTransport transport = (NewsmanTransport) session.getTransport("newsman");
    transport.connect();
    opened.add(transport);
    return transport;
  }

  /** Closing a transport also stops the thread that delivers its events. */
  @AfterEach
  void closeTheTransports() throws MessagingException {
    for (Transport transport : opened) {
      transport.close();
    }
  }

  private static byte[] bytesOf(Part part) throws Exception {
    try (InputStream in = part.getInputStream()) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      byte[] buffer = new byte[4096];
      for (int n = in.read(buffer); n > 0; n = in.read(buffer)) {
        out.write(buffer, 0, n);
      }
      return out.toByteArray();
    }
  }

  private static Address[] addresses(String... emails) throws MessagingException {
    Address[] addresses = new Address[emails.length];
    for (int i = 0; i < emails.length; i++) {
      addresses[i] = new InternetAddress(emails[i]);
    }
    return addresses;
  }

  /** Receives the events of a transport, which Jakarta Mail delivers on a thread of its own. */
  private static final class Events implements TransportListener {
    private final BlockingQueue<String> kinds = new LinkedBlockingQueue<>();
    private final BlockingQueue<TransportEvent> events = new LinkedBlockingQueue<>();

    @Override
    public void messageDelivered(TransportEvent e) {
      events.add(e);
      kinds.add("delivered");
    }

    @Override
    public void messageNotDelivered(TransportEvent e) {
      events.add(e);
      kinds.add("not delivered");
    }

    @Override
    public void messagePartiallyDelivered(TransportEvent e) {
      events.add(e);
      kinds.add("partially delivered");
    }

    /** The kind of the next event; waits for it, null when none comes. */
    String kind() throws InterruptedException {
      return kinds.poll(5, TimeUnit.SECONDS);
    }

    /** The next event; waits for it. */
    TransportEvent event() throws InterruptedException {
      TransportEvent event = events.poll(5, TimeUnit.SECONDS);
      assertNotNull(event, "no transport event came");
      return event;
    }
  }

  @Test
  void aPlainTextMessageIsSentRawToTheListOfTheSettings() throws Exception {
    api.reply(List.of(Support.queued("john@example.org")));
    MimeMessage message = Support.message(session);

    Transport.send(message);

    assertEquals(1, api.requests().size());
    assertEquals("transactional.messageSendRaw", api.lastRequest().operation());
    assertEquals("12345", String.valueOf(api.lastRequest().param("list_id")));
    assertNull(api.lastRequest().param("account_id"));
    assertEquals(List.of("john@example.org"), Support.recipients(api));
    MimeMessage sent = Support.sent(api, session);
    assertEquals("Your order", sent.getSubject());
    assertEquals("shop@example.org", sent.getFrom()[0].toString());
    assertEquals("john@example.org", sent.getRecipients(Message.RecipientType.TO)[0].toString());
    assertEquals("Thank you.", sent.getContent());
    assertEquals(message.getMessageID(), sent.getMessageID());
    assertNotNull(sent.getHeader("MIME-Version"));
  }

  @Test
  void anHtmlMessageWithATextAlternativeKeepsBothParts() throws Exception {
    api.reply(List.of(Support.queued("john@example.org")));
    MimeMessage message = Support.message(session);
    MimeBodyPart text = new MimeBodyPart();
    text.setText("Thank you.", "UTF-8");
    MimeBodyPart html = new MimeBodyPart();
    html.setContent("<p>Thank <b>you</b>.</p>", "text/html; charset=UTF-8");
    MimeMultipart alternative = new MimeMultipart("alternative");
    alternative.addBodyPart(text);
    alternative.addBodyPart(html);
    message.setContent(alternative);

    Transport.send(message);

    MimeMessage sent = Support.sent(api, session);
    assertTrue(sent.isMimeType("multipart/alternative"));
    MimeMultipart parts = (MimeMultipart) sent.getContent();
    assertEquals(2, parts.getCount());
    assertTrue(parts.getBodyPart(0).isMimeType("text/plain"));
    assertEquals("Thank you.", parts.getBodyPart(0).getContent());
    assertTrue(parts.getBodyPart(1).isMimeType("text/html"));
    assertEquals("<p>Thank <b>you</b>.</p>", parts.getBodyPart(1).getContent());
  }

  @Test
  void anAttachmentArrivesWithItsNameAndItsBytes() throws Exception {
    api.reply(List.of(Support.queued("john@example.org")));
    byte[] pdf = new byte[600];
    for (int i = 0; i < pdf.length; i++) {
      pdf[i] = (byte) i;
    }
    MimeMessage message = Support.message(session);
    MimeBodyPart text = new MimeBodyPart();
    text.setText("The invoice is attached.");
    MimeBodyPart attachment = new MimeBodyPart();
    attachment.setDataHandler(new DataHandler(new ByteArrayDataSource(pdf, "application/pdf")));
    attachment.setFileName("invoice.pdf");
    attachment.setDisposition(Part.ATTACHMENT);
    MimeMultipart mixed = new MimeMultipart("mixed");
    mixed.addBodyPart(text);
    mixed.addBodyPart(attachment);
    message.setContent(mixed);

    Transport.send(message);

    MimeMultipart parts = (MimeMultipart) Support.sent(api, session).getContent();
    assertEquals(2, parts.getCount());
    BodyPart sent = parts.getBodyPart(1);
    assertEquals("invoice.pdf", sent.getFileName());
    assertEquals(Part.ATTACHMENT, sent.getDisposition());
    assertTrue(sent.isMimeType("application/pdf"));
    assertArrayEquals(pdf, bytesOf(sent));
  }

  @Test
  void anInlineImageKeepsItsContentId() throws Exception {
    api.reply(List.of(Support.queued("john@example.org")));
    byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 1, 2, 3, (byte) 0xff};
    MimeMessage message = Support.message(session);
    MimeBodyPart html = new MimeBodyPart();
    html.setContent("<p><img src=\"cid:logo\"></p>", "text/html; charset=UTF-8");
    MimeBodyPart image = new MimeBodyPart();
    image.setDataHandler(new DataHandler(new ByteArrayDataSource(png, "image/png")));
    image.setContentID("<logo>");
    image.setDisposition(Part.INLINE);
    MimeMultipart related = new MimeMultipart("related");
    related.addBodyPart(html);
    related.addBodyPart(image);
    message.setContent(related);

    Transport.send(message);

    MimeMessage sent = Support.sent(api, session);
    assertTrue(sent.isMimeType("multipart/related"));
    MimeBodyPart sentImage = (MimeBodyPart) ((MimeMultipart) sent.getContent()).getBodyPart(1);
    assertEquals("<logo>", sentImage.getContentID());
    assertEquals(Part.INLINE, sentImage.getDisposition());
    assertArrayEquals(png, bytesOf(sentImage));
  }

  @Test
  void ccAndBccGetACopyAndTheBccLineIsNotInTheMessage() throws Exception {
    api.reply(
        List.of(
            Support.queued("john@example.org"),
            Support.queued("anna@example.org"),
            Support.queued("hidden@example.org")));
    MimeMessage message = Support.message(session);
    message.setRecipients(Message.RecipientType.CC, "Anna <anna@example.org>");
    message.setRecipients(Message.RecipientType.BCC, "hidden@example.org");

    Transport.send(message);

    assertEquals(
        List.of("john@example.org", "anna@example.org", "hidden@example.org"),
        Support.recipients(api));
    String mime = Support.mime(api);
    assertFalse(mime.toLowerCase().contains("bcc"), mime);
    assertFalse(mime.contains("hidden@example.org"), mime);
    assertTrue(mime.contains("Cc: Anna <anna@example.org>"), mime);
    // The message of the application still has its Bcc.
    assertEquals(1, message.getRecipients(Message.RecipientType.BCC).length);
  }

  @Test
  void theMessageGoesOnlyToTheAddressesGivenNotToThoseOfItsHeaders() throws Exception {
    api.reply(List.of(Support.queued("other@example.org")));
    MimeMessage message = Support.message(session);
    message.setRecipients(Message.RecipientType.CC, "anna@example.org");

    Transport.send(message, addresses("other@example.org"));

    assertEquals(List.of("other@example.org"), Support.recipients(api));
    assertTrue(Support.mime(api).contains("To: john@example.org"));
  }

  @Test
  void replyToAndCustomHeadersAreKept() throws Exception {
    api.reply(List.of(Support.queued("john@example.org")));
    MimeMessage message = Support.message(session);
    message.setReplyTo(addresses("help@example.org"));
    message.setHeader("X-Order-Id", "A-1001");
    message.setHeader("List-Unsubscribe", "<https://example.org/unsubscribe>");

    Transport.send(message);

    MimeMessage sent = Support.sent(api, session);
    assertEquals("help@example.org", sent.getReplyTo()[0].toString());
    assertEquals("A-1001", sent.getHeader("X-Order-Id", null));
    assertEquals("<https://example.org/unsubscribe>", sent.getHeader("List-Unsubscribe", null));
  }

  @Test
  void aSubjectAndNamesThatAreNotAsciiAreSentEncoded() throws Exception {
    api.reply(List.of(Support.queued("stefan@example.org")));
    MimeMessage message = new MimeMessage(session);
    message.setFrom(new InternetAddress("shop@example.org", "Magazinul Ștefan", "UTF-8"));
    message.setRecipient(
        Message.RecipientType.TO,
        new InternetAddress("stefan@example.org", "Ștefan Țăranu", "UTF-8"));
    message.setSubject("Comanda ta a fost livrată – mulțumim", "UTF-8");
    message.setText("Îți mulțumim, Ștefan.", "UTF-8");

    Transport.send(message);

    String mime = Support.mime(api);
    assertTrue(mime.chars().allMatch(c -> c < 128), "the MIME text must be ASCII");
    assertEquals(List.of("stefan@example.org"), Support.recipients(api));
    MimeMessage sent = Support.sent(api, session);
    assertEquals("Comanda ta a fost livrată – mulțumim", sent.getSubject());
    assertEquals("Magazinul Ștefan", ((InternetAddress) sent.getFrom()[0]).getPersonal());
    assertEquals(
        "Ștefan Țăranu",
        ((InternetAddress) sent.getRecipients(Message.RecipientType.TO)[0]).getPersonal());
    assertEquals("Îți mulțumim, Ștefan.", sent.getContent());
  }

  @Test
  void aMessageThatWasNotSavedIsSavedWhenItIsWritten() throws Exception {
    api.reply(List.of(Support.queued("john@example.org")));
    MimeMessage message = Support.message(session);
    NewsmanTransport transport = connected();

    transport.sendMessage(message, message.getAllRecipients());

    MimeMessage sent = Support.sent(api, session);
    assertNotNull(sent.getMessageID());
    assertNotNull(sent.getHeader("MIME-Version"));
    assertEquals("Thank you.", sent.getContent());
  }

  @Test
  void anAddressGivenTwiceIsSentOnce() throws Exception {
    api.reply(List.of(Support.queued("john@example.org")));
    Events events = new Events();
    NewsmanTransport transport = connected();
    transport.addTransportListener(events);
    Address[] twice = addresses("john@example.org", "John@Example.org");

    transport.sendMessage(Support.message(session), twice);

    assertEquals(List.of("john@example.org"), Support.recipients(api));
    assertArrayEquals(twice, events.event().getValidSentAddresses());
  }

  @Test
  void aGroupAddressIsSentToItsMembers() throws Exception {
    api.reply(List.of(Support.queued("john@example.org"), Support.queued("anna@example.org")));
    NewsmanTransport transport = connected();
    Address[] group = InternetAddress.parse("team: john@example.org, anna@example.org;");

    transport.sendMessage(Support.message(session), group);

    assertEquals(List.of("john@example.org", "anna@example.org"), Support.recipients(api));
  }

  @Test
  void noAddressOrAnEmptyGroupSendsNothing() throws Exception {
    NewsmanTransport transport = connected();
    MimeMessage message = Support.message(session);

    assertThrows(SendFailedException.class, () -> transport.sendMessage(message, new Address[0]));
    assertThrows(SendFailedException.class, () -> transport.sendMessage(message, null));
    assertThrows(
        SendFailedException.class,
        () -> transport.sendMessage(message, InternetAddress.parse("undisclosed-recipients:;")));
    assertTrue(api.requests().isEmpty());
  }

  @Test
  void theListenersAreToldThatTheMessageWasDelivered() throws Exception {
    api.reply(List.of(Support.queued("john@example.org")));
    Events events = new Events();
    NewsmanTransport transport = connected();
    transport.addTransportListener(events);
    MimeMessage message = Support.message(session);

    transport.sendMessage(message, message.getAllRecipients());

    assertEquals("delivered", events.kind());
    TransportEvent event = events.event();
    assertSame(message, event.getMessage());
    assertSame(transport, event.getSource());
    assertArrayEquals(addresses("john@example.org"), event.getValidSentAddresses());
    assertEquals(0, event.getValidUnsentAddresses().length);
    assertEquals(0, event.getInvalidAddresses().length);
    assertEquals("send-john@example.org", transport.lastResults().get(0).sendId());
  }

  @Test
  void aPartialFailureListsTheAddressesTakenRefusedAndNotAnswered() throws Exception {
    api.reply(
        List.of(
            Support.queued("john@example.org"),
            Support.rejected("gone@example.org", "unsubscribed")));
    Events events = new Events();
    NewsmanTransport transport = connected();
    transport.addTransportListener(events);
    MimeMessage message = Support.message(session);
    Address[] three = addresses("john@example.org", "gone@example.org", "silent@example.org");

    SendFailedException failure =
        assertThrows(SendFailedException.class, () -> transport.sendMessage(message, three));

    assertArrayEquals(addresses("john@example.org"), failure.getValidSentAddresses());
    assertArrayEquals(addresses("gone@example.org"), failure.getInvalidAddresses());
    assertArrayEquals(addresses("silent@example.org"), failure.getValidUnsentAddresses());
    assertEquals(
        "NewsMAN did not take the message for 2 of 3 recipients: gone@example.org"
            + " (unsubscribed), silent@example.org (no answer for this address).",
        failure.getMessage());
    assertEquals("partially delivered", events.kind());
    TransportEvent event = events.event();
    assertArrayEquals(addresses("john@example.org"), event.getValidSentAddresses());
    assertArrayEquals(addresses("gone@example.org"), event.getInvalidAddresses());
    assertArrayEquals(addresses("silent@example.org"), event.getValidUnsentAddresses());
    assertEquals(2, transport.lastResults().size());
  }

  @Test
  void aMessageNobodyGetsIsNotDelivered() throws Exception {
    api.reply(List.of(Support.rejected("john@example.org", "bounced")));
    Events events = new Events();
    NewsmanTransport transport = connected();
    transport.addTransportListener(events);
    MimeMessage message = Support.message(session);

    SendFailedException failure =
        assertThrows(
            SendFailedException.class,
            () -> transport.sendMessage(message, message.getAllRecipients()));

    assertEquals(0, failure.getValidSentAddresses().length);
    assertArrayEquals(addresses("john@example.org"), failure.getInvalidAddresses());
    assertEquals("not delivered", events.kind());
  }

  @Test
  void thePartialFailureComesThroughTheStaticSend() throws Exception {
    api.reply(
        List.of(Support.queued("john@example.org"), Support.rejected("anna@example.org", "bad")));
    MimeMessage message = Support.message(session);
    message.setRecipients(Message.RecipientType.CC, "anna@example.org");

    SendFailedException failure =
        assertThrows(SendFailedException.class, () -> Transport.send(message));

    assertArrayEquals(addresses("john@example.org"), failure.getValidSentAddresses());
    assertArrayEquals(addresses("anna@example.org"), failure.getInvalidAddresses());
  }

  @Test
  void anApiErrorIsAMessagingExceptionWithTheSdkExceptionAsCause() throws Exception {
    api.replyError(500, "Internal error");
    Events events = new Events();
    NewsmanTransport transport = connected();
    transport.addTransportListener(events);
    MimeMessage message = Support.message(session);

    MessagingException failure =
        assertThrows(
            MessagingException.class,
            () -> transport.sendMessage(message, message.getAllRecipients()));

    assertFalse(failure instanceof SendFailedException);
    ApiException cause = assertInstanceOf(ApiException.class, failure.getCause());
    assertEquals(500, cause.code());
    assertTrue(failure.getMessage().contains("Internal error"), failure.getMessage());
    assertEquals("not delivered", events.kind());
    assertArrayEquals(
        addresses("john@example.org"), events.event().getValidUnsentAddresses());
    assertTrue(transport.lastResults().isEmpty());
    assertTrue(transport.isConnected(), "a failed call leaves the transport usable");
  }

  @Test
  void aNetworkFailureIsAMessagingExceptionWithTheSdkExceptionAsCause() throws Exception {
    api.fail();
    MimeMessage message = Support.message(session);

    MessagingException failure =
        assertThrows(MessagingException.class, () -> Transport.send(message));

    assertInstanceOf(TransportException.class, failure.getCause());
    assertEquals(1, api.requests().size(), "a send that may have arrived is not repeated");
  }

  @Test
  void aWrongKeyIsAnAuthenticationFailedException() throws Exception {
    api.replyError(403, "Invalid API Key");
    MimeMessage message = Support.message(session);

    AuthenticationFailedException failure =
        assertThrows(AuthenticationFailedException.class, () -> Transport.send(message));

    assertInstanceOf(AuthenticationException.class, failure.getCause());
    assertFalse(Support.allMessages(failure).contains("testkey"));
  }

  @Test
  void aBodyThatIsNotTextIsRefusedBeforeAnythingIsSent() throws Exception {
    MimeMessage message = Support.message(session);
    message.setText("café", "ISO-8859-1");
    message.setHeader("Content-Transfer-Encoding", "8bit");

    MessagingException failure =
        assertThrows(MessagingException.class, () -> Transport.send(message));

    assertInstanceOf(InvalidArgumentException.class, failure.getCause());
    assertTrue(api.requests().isEmpty());
  }

  @Test
  void aTransportIsUsedForManyMessagesAndConnectsAgainAfterItIsClosed() throws Exception {
    api.always(request -> List.of(Support.queued("john@example.org")));
    NewsmanTransport transport = (NewsmanTransport) session.getTransport("newsman");
    MimeMessage message = Support.message(session);
    assertFalse(transport.isConnected());
    assertThrows(
        IllegalStateException.class,
        () -> transport.sendMessage(message, message.getAllRecipients()));

    transport.connect();
    assertTrue(transport.isConnected());
    transport.sendMessage(message, message.getAllRecipients());
    transport.sendMessage(message, message.getAllRecipients());
    assertTrue(transport.isConnected());
    assertThrows(IllegalStateException.class, transport::connect);

    transport.close();
    assertFalse(transport.isConnected());
    assertThrows(
        IllegalStateException.class,
        () -> transport.sendMessage(message, message.getAllRecipients()));
    transport.close();

    transport.connect();
    transport.sendMessage(message, message.getAllRecipients());
    transport.close();
    assertEquals(3, api.requests().size());
  }

  @Test
  void onlyMimeMessagesWithInternetAddressesAreSent() throws Exception {
    NewsmanTransport transport = connected();
    MimeMessage message = Support.message(session);
    Address news =
        new Address() {
          private static final long serialVersionUID = 1L;

          @Override
          public String getType() {
            return "news";
          }

          @Override
          public String toString() {
            return "comp.lang.java";
          }

          @Override
          public boolean equals(Object other) {
            return other == this;
          }

          @Override
          public int hashCode() {
            return 1;
          }
        };

    MessagingException failure =
        assertThrows(
            MessagingException.class,
            () -> transport.sendMessage(message, new Address[] {news}));
    assertEquals("comp.lang.java is not an InternetAddress", failure.getMessage());
    assertThrows(
        MessagingException.class,
        () -> transport.sendMessage(null, addresses("john@example.org")));
    assertTrue(api.requests().isEmpty());
  }
}
