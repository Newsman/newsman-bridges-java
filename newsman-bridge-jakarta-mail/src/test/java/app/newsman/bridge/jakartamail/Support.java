package app.newsman.bridge.jakartamail;

import app.newsman.sdk.testing.MockApi;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/** What the tests share: sessions that talk to the mock API and readers of what was sent. */
final class Support {
  private Support() {}

  /** Properties of a session whose transport sends to the mock API, list 12345. */
  static Properties properties(MockApi api) {
    Properties props = new Properties();
    props.setProperty("mail.transport.protocol", "newsman");
    props.setProperty("mail.transport.protocol.rfc822", "newsman");
    props.setProperty(NewsmanTransport.LIST_ID, "12345");
    props.put(NewsmanTransport.CLIENT, api.client());
    return props;
  }

  static Session session(MockApi api) {
    return Session.getInstance(properties(api));
  }

  /** A plain text message from shop@example.org to john@example.org. */
  static MimeMessage message(Session session) throws MessagingException {
    MimeMessage message = new MimeMessage(session);
    message.setFrom("shop@example.org");
    message.setRecipients(Message.RecipientType.TO, "john@example.org");
    message.setSubject("Your order");
    message.setText("Thank you.");
    return message;
  }

  /** The answer of NewsMAN for an address it took. */
  static Map<String, Object> queued(String email) {
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("email", email);
    result.put("status", "queued");
    result.put("reason", "");
    result.put("send_id", "send-" + email);
    return result;
  }

  /** The answer of NewsMAN for an address it refused. */
  static Map<String, Object> rejected(String email, String reason) {
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("email", email);
    result.put("status", "rejected");
    result.put("reason", reason);
    result.put("send_id", "");
    return result;
  }

  /** The MIME text of the last message sent to the mock API. */
  static String mime(MockApi api) {
    return (String) api.lastRequest().param("mime_message");
  }

  /** The last message sent to the mock API, read back by Jakarta Mail. */
  static MimeMessage sent(MockApi api, Session session) throws MessagingException {
    return new MimeMessage(
        session, new ByteArrayInputStream(mime(api).getBytes(StandardCharsets.UTF_8)));
  }

  /** The recipients of the last message sent to the mock API. */
  static List<String> recipients(MockApi api) {
    List<String> recipients = new ArrayList<>();
    for (Object recipient : (List<?>) api.lastRequest().param("recipients")) {
      recipients.add((String) recipient);
    }
    return recipients;
  }

  /** The messages of an exception and of its causes, joined. */
  static String allMessages(Throwable failure) {
    StringBuilder text = new StringBuilder();
    for (Throwable t = failure; t != null; t = t.getCause()) {
      text.append(t).append('\n');
    }
    return text.toString();
  }
}
