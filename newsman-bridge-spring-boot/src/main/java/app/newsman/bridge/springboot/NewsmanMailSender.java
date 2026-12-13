package app.newsman.bridge.springboot;

import app.newsman.sdk.AuthenticationException;
import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.NewsmanException;
import app.newsman.sdk.message.SendResult;
import app.newsman.sdk.message.TransactionalMailer;
import jakarta.mail.Address;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMailMessage;
import org.springframework.mail.javamail.MimeMessageHelper;

/**
 * A {@link JavaMailSender} that sends through the NewsMAN transactional API instead of an SMTP
 * server.
 *
 * <pre>{@code
 * MimeMessage message = mailSender.createMimeMessage();
 * MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
 * helper.setFrom("shop@example.org");
 * helper.setTo("john@example.org");
 * helper.setSubject("Your order");
 * helper.setText("Thank you.", "<p>Thank you.</p>");
 * mailSender.send(message);
 * }</pre>
 *
 * <p>A message goes as the MIME text Spring built ({@code transactional.messageSendRaw}), so its
 * attachments, Cc, Reply-To and other headers stay as the application made them. It is sent to
 * its To, Cc and Bcc addresses; the Bcc header is not part of what is sent. A {@link
 * SimpleMailMessage} is turned into a MIME message first, with its text in UTF-8.
 *
 * <p>Failures are reported the way Spring's own sender reports them:
 *
 * <ul>
 *   <li>{@link MailAuthenticationException} when NewsMAN refuses the API key;
 *   <li>{@link MailSendException} when NewsMAN did not take a message, with the messages that
 *       failed and why in {@link MailSendException#getFailedMessages()}; the other messages of
 *       the call were sent. A message NewsMAN rejected for one of its recipients counts as
 *       failed;
 *   <li>{@link MailParseException} when a message cannot be read or written.
 * </ul>
 *
 * <p>The sender cannot be changed and is safe for use by many threads at once.
 */
public final class NewsmanMailSender implements JavaMailSender {
  // Not sent: the other recipients must not see the hidden ones.
  private static final String[] HIDDEN_HEADERS = {"Bcc", "Resent-Bcc"};

  private final TransactionalMailer mailer;
  private final Session session;

  /**
   * Makes a sender.
   *
   * @param mailer the mailer of the SDK: it knows the client, the list and the SMTP account
   * @throws InvalidArgumentException when there is no mailer
   */
  public NewsmanMailSender(TransactionalMailer mailer) {
    if (mailer == null) {
      throw new InvalidArgumentException("NewsmanMailSender needs a TransactionalMailer.");
    }
    this.mailer = mailer;
    this.session = Session.getInstance(new Properties());
  }

  /**
   * The mailer of the SDK the sender sends with, for what a {@link JavaMailSender} cannot do
   * (stored templates, the status of a send).
   *
   * @return the mailer
   */
  public TransactionalMailer mailer() {
    return mailer;
  }

  /**
   * Makes an empty MIME message, to fill with a {@link MimeMessageHelper}. Give the helper the
   * encoding ("UTF-8") when the text is not plain ASCII.
   *
   * @return the message
   */
  @Override
  public MimeMessage createMimeMessage() {
    return new MimeMessage(session);
  }

  /**
   * Reads a MIME message from its text.
   *
   * @param contentStream the raw MIME text
   * @return the message
   * @throws MailParseException when the text cannot be read as a message
   */
  @Override
  public MimeMessage createMimeMessage(InputStream contentStream) throws MailException {
    try {
      return new MimeMessage(session, contentStream);
    } catch (MessagingException e) {
      throw new MailParseException("Could not parse raw MIME content", e);
    }
  }

  /**
   * Sends plain text messages.
   *
   * @param simpleMessages the messages
   * @throws MailParseException when a message cannot be turned into a MIME message (nothing is
   *     sent)
   * @throws MailAuthenticationException when NewsMAN refuses the API key
   * @throws MailSendException when NewsMAN did not take one or more of the messages
   */
  @Override
  public void send(SimpleMailMessage... simpleMessages) throws MailException {
    MimeMessage[] mimeMessages = new MimeMessage[simpleMessages.length];
    for (int i = 0; i < simpleMessages.length; i++) {
      MimeMailMessage message =
          new MimeMailMessage(new MimeMessageHelper(createMimeMessage(), "UTF-8"));
      simpleMessages[i].copyTo(message);
      mimeMessages[i] = message.getMimeMessage();
    }
    send(mimeMessages, simpleMessages);
  }

  /**
   * Sends MIME messages.
   *
   * @param mimeMessages the messages
   * @throws MailAuthenticationException when NewsMAN refuses the API key
   * @throws MailSendException when NewsMAN did not take one or more of the messages
   */
  @Override
  public void send(MimeMessage... mimeMessages) throws MailException {
    send(mimeMessages, mimeMessages);
  }

  /**
   * Sends one MIME message and returns what NewsMAN answered, for an application that keeps the
   * id of the send or looks at each recipient.
   *
   * <pre>{@code
   * List<SendResult> results = mailSender.sendForResults(message);
   * String sendId = results.get(0).sendId();
   * }</pre>
   *
   * @param mimeMessage the message
   * @return one result per recipient: {@code queued} means NewsMAN took the message, {@code
   *     rejected} that it did not (the reason is in the result; no exception is thrown for it)
   * @throws MailParseException when the message cannot be written as MIME text
   * @throws MailAuthenticationException when NewsMAN refuses the API key
   * @throws MailSendException when the message has no recipient or the call fails
   */
  public List<SendResult> sendForResults(MimeMessage mimeMessage) throws MailException {
    try {
      return deliver(mimeMessage);
    } catch (AuthenticationException e) {
      throw refusedKey(e);
    } catch (MessagingException | IOException e) {
      throw notWritten(e);
    } catch (NewsmanException e) {
      throw new MailSendException("NewsMAN did not take the message: " + e.getMessage(), e);
    }
  }

  private void send(MimeMessage[] mimeMessages, Object[] originals) {
    Map<Object, Exception> failed = new LinkedHashMap<>();
    for (int i = 0; i < mimeMessages.length; i++) {
      try {
        String rejected = rejected(deliver(mimeMessages[i]));
        if (rejected != null) {
          failed.put(originals[i], new MailSendException(rejected));
        }
      } catch (AuthenticationException e) {
        // The messages left would fail the same way.
        throw refusedKey(e);
      } catch (MessagingException | IOException e) {
        failed.put(originals[i], notWritten(e));
      } catch (NewsmanException e) {
        failed.put(originals[i], e);
      }
    }
    if (!failed.isEmpty()) {
      throw new MailSendException(
          "NewsMAN did not take " + failed.size() + " of " + mimeMessages.length + " messages",
          failed.values().iterator().next(),
          failed);
    }
  }

  /** Writes the message as MIME text and hands it to NewsMAN for its To, Cc and Bcc addresses. */
  private List<SendResult> deliver(MimeMessage message) throws MessagingException, IOException {
    if (message.getSentDate() == null) {
      message.setSentDate(new Date());
    }
    String messageId = message.getMessageID();
    message.saveChanges();
    if (messageId != null) {
      // The id the application gave stays.
      message.setHeader("Message-ID", messageId);
    }
    Set<String> recipients = new LinkedHashSet<>();
    Address[] addresses = message.getAllRecipients();
    if (addresses != null) {
      for (Address address : addresses) {
        add(recipients, address);
      }
    }
    if (recipients.isEmpty()) {
      throw new InvalidArgumentException(
          "The message has no recipient: set its To, Cc or Bcc address.");
    }
    ByteArrayOutputStream mime = new ByteArrayOutputStream();
    message.writeTo(mime, HIDDEN_HEADERS);
    return mailer.sendRaw(mime.toByteArray(), recipients.toArray(new String[0]));
  }

  private static void add(Set<String> recipients, Address address) throws MessagingException {
    if (!(address instanceof InternetAddress)) {
      return;
    }
    InternetAddress internet = (InternetAddress) address;
    if (internet.isGroup()) {
      InternetAddress[] members = internet.getGroup(false);
      if (members != null) {
        for (InternetAddress member : members) {
          add(recipients, member);
        }
      }
    } else if (internet.getAddress() != null && !internet.getAddress().trim().isEmpty()) {
      recipients.add(internet.getAddress().trim());
    }
  }

  /** What to say about the recipients NewsMAN rejected; null when it took the message for all. */
  private static String rejected(List<SendResult> results) {
    StringBuilder text = null;
    for (SendResult result : results) {
      if (!"rejected".equals(result.status())) {
        continue;
      }
      if (text == null) {
        text = new StringBuilder("NewsMAN rejected the message for ");
      } else {
        text.append(", ");
      }
      text.append(result.email());
      if (!result.reason().isEmpty()) {
        text.append(" (").append(result.reason()).append(')');
      }
    }
    return text == null ? null : text.toString();
  }

  private static MailAuthenticationException refusedKey(AuthenticationException e) {
    return new MailAuthenticationException("NewsMAN refused the API key: " + e.getMessage(), e);
  }

  private static MailParseException notWritten(Exception e) {
    return new MailParseException("The message could not be written as MIME text", e);
  }

  /** What the sender sends through; never the API key. */
  @Override
  public String toString() {
    return "NewsmanMailSender{listId: "
        + mailer.listId()
        + ", accountId: "
        + mailer.accountId()
        + "}";
  }
}
