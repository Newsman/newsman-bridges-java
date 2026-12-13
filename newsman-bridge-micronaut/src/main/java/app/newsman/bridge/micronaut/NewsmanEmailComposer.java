package app.newsman.bridge.micronaut;

import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.message.Address;
import app.newsman.sdk.message.InlineImage;
import app.newsman.sdk.message.Recipient;
import io.micronaut.context.annotation.Requires;
import io.micronaut.email.Attachment;
import io.micronaut.email.Body;
import io.micronaut.email.BodyType;
import io.micronaut.email.Contact;
import io.micronaut.email.Email;
import io.micronaut.email.EmailComposer;
import io.micronaut.email.EmailException;
import jakarta.inject.Singleton;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Turns an email of Micronaut Email into an email of the NewsMAN SDK: the sender, the
 * recipients, Cc, Bcc, Reply-To, the subject, the text and the HTML body and the attachments.
 *
 * <ul>
 *   <li>NewsMAN sends each recipient a copy of their own. With one recipient the people in Cc
 *       are a real Cc; with several recipients they are recipients too, so that nobody gets the
 *       message twice. Bcc addresses get a hidden copy. An email with Bcc addresses only is sent
 *       to each of them, apart.
 *   <li>NewsMAN takes one Reply-To address: the last one of the email.
 *   <li>An attachment with the disposition "inline" and a content id becomes an image the HTML
 *       body shows with {@code <img src="cid:...">}.
 * </ul>
 *
 * <p>The composer keeps nothing between calls: it is safe for use by many threads at once.
 */
@Singleton
@Requires(classes = EmailComposer.class)
@Requires(property = "newsman.mail.enabled", value = "true")
public final class NewsmanEmailComposer
    implements EmailComposer<app.newsman.sdk.message.Email.Builder> {
  /** Makes the composer. */
  public NewsmanEmailComposer() {}

  /**
   * Starts the NewsMAN email of a Micronaut email. What NewsMAN has and Micronaut Email does
   * not (a stored template, values for placeholders, extra headers) can be added to the builder
   * that is returned.
   *
   * @param email the email
   * @return the builder of the NewsMAN email, not built yet
   * @throws EmailException when a part of the email cannot be used (an attachment without a
   *     name, for example)
   */
  @Override
  public app.newsman.sdk.message.Email.Builder compose(Email email) throws EmailException {
    if (email == null) {
      throw new EmailException("NewsMAN needs an email to send.");
    }
    try {
      return composed(email);
    } catch (InvalidArgumentException e) {
      throw new EmailException(e);
    }
  }

  private static app.newsman.sdk.message.Email.Builder composed(Email email) {
    app.newsman.sdk.message.Email.Builder builder = app.newsman.sdk.message.Email.builder();
    Contact from = email.getFrom();
    if (from != null) {
      builder.from(from.getEmail(), from.getName());
    }

    List<Recipient> to = new ArrayList<>();
    for (Contact contact : contacts(email.getTo())) {
      to.add(Recipient.of(contact.getEmail(), contact.getName()));
    }
    List<Address> cc = new ArrayList<>();
    for (Contact contact : contacts(email.getCc())) {
      cc.add(Address.of(contact.getEmail(), contact.getName()));
    }
    Collection<Contact> bcc = contacts(email.getBcc());
    if (to.isEmpty() && cc.isEmpty()) {
      // Hidden recipients only: each gets a copy of their own and sees nobody else.
      for (Contact contact : bcc) {
        to.add(Recipient.of(contact.getEmail(), contact.getName()));
      }
      builder.toAndCc(to, cc);
    } else {
      builder.toAndCc(to, cc);
      for (Contact contact : bcc) {
        builder.bcc(contact.getEmail());
      }
    }

    Contact replyTo = email.getReplyTo();
    if (replyTo != null) {
      builder.replyTo(replyTo.getEmail(), replyTo.getName());
    }
    builder.subject(email.getSubject());

    Body body = email.getBody();
    if (body != null) {
      body.get(BodyType.HTML).ifPresent(builder::html);
      body.get(BodyType.TEXT).ifPresent(builder::text);
    }

    List<Attachment> attachments = email.getAttachments();
    if (attachments != null) {
      for (Attachment attachment : attachments) {
        add(builder, attachment);
      }
    }
    return builder;
  }

  private static void add(app.newsman.sdk.message.Email.Builder builder, Attachment attachment) {
    if (attachment == null) {
      return;
    }
    String id = attachment.getId();
    boolean shown = "inline".equalsIgnoreCase(attachment.getDisposition());
    if (shown && id != null && !id.isEmpty()) {
      InlineImage image =
          InlineImage.of(contentId(id), attachment.getContent(), attachment.getContentType());
      String name = attachment.getFilename();
      builder.image(name == null || name.isEmpty() ? image : image.withName(name));
    } else {
      builder.attach(
          app.newsman.sdk.message.Attachment.of(
              attachment.getFilename(), attachment.getContent(), attachment.getContentType()));
    }
  }

  /** The content id without the angle brackets of its header form. */
  private static String contentId(String id) {
    String text = id.trim();
    if (text.length() > 2 && text.startsWith("<") && text.endsWith(">")) {
      text = text.substring(1, text.length() - 1);
    }
    return text;
  }

  private static Collection<Contact> contacts(Collection<Contact> contacts) {
    return contacts == null ? List.of() : contacts;
  }
}
