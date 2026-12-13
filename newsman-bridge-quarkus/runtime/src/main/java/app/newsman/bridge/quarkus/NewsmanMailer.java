package app.newsman.bridge.quarkus;

import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.NewsmanException;
import app.newsman.sdk.message.Address;
import app.newsman.sdk.message.Attachment;
import app.newsman.sdk.message.Email;
import app.newsman.sdk.message.InlineImage;
import app.newsman.sdk.message.Recipient;
import app.newsman.sdk.message.SendResult;
import app.newsman.sdk.message.TransactionalMailer;
import io.quarkus.mailer.Mail;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import org.eclipse.microprofile.config.ConfigProvider;

/**
 * Sends Quarkus {@code Mail} objects through the NewsMAN transactional API, not through an SMTP
 * server. It needs {@code quarkus.newsman.api-key} and {@code quarkus.newsman.list-id}.
 *
 * <pre>{@code
 * @Inject NewsmanMailer mailer;
 *
 * List<SendResult> results = mailer.send(
 *     Mail.withHtml("john@example.org", "Your order", "<p>Thank you.</p>")
 *         .setFrom("shop@example.org")
 *         .addAttachment("invoice.pdf", pdf, "application/pdf"));
 * }</pre>
 *
 * <p>{@link #send(Mail)} makes an HTTP call and waits for the answer: call it from a worker
 * thread ({@code @Blocking}), never from an event loop thread. {@link #sendAsync(Mail)} does the
 * same work on the worker pool. The Quarkus {@code Mailer} bean is not replaced: it keeps
 * sending through SMTP.
 *
 * <p>The bean is safe for use by many threads at once.
 */
@Singleton
public final class NewsmanMailer {
  private final Instance<TransactionalMailer> mailer;

  /**
   * Makes the mailer; Quarkus calls it.
   *
   * @param mailer the mailer of the SDK, looked up at the first send
   */
  @Inject
  public NewsmanMailer(Instance<TransactionalMailer> mailer) {
    this.mailer = mailer;
  }

  /**
   * Sends one mail and waits for the answer of NewsMAN. Blocking: call it from a worker thread.
   * A send is not tried again by itself: NewsMAN may have taken the message.
   *
   * @param mail the mail; its sender is {@code Mail.setFrom}, or the setting {@code
   *     quarkus.mailer.from}
   * @return one result per recipient. {@code queued} means NewsMAN took the message, not that it
   *     was delivered. The list cannot be changed.
   * @throws InvalidArgumentException when the mail has no sender, recipient, subject or body, or
   *     a part of it is not valid (nothing is sent)
   * @throws NewsmanNotConfiguredException when the API key or the list id is not set
   * @throws NewsmanException when the call fails
   */
  public List<SendResult> send(Mail mail) {
    return mailer.get().send(toEmail(mail));
  }

  /**
   * Sends several mails, one after another, and waits for the answers. Blocking: call it from a
   * worker thread. It stops at the first mail that fails; the mails before it were sent.
   *
   * @param mails the mails
   * @return the results of all the mails, in their order; the list cannot be changed
   * @throws InvalidArgumentException when a mail is not valid
   * @throws NewsmanNotConfiguredException when the API key or the list id is not set
   * @throws NewsmanException when a call fails
   */
  public List<SendResult> send(Mail... mails) {
    List<SendResult> results = new ArrayList<>();
    if (mails != null) {
      for (Mail mail : mails) {
        results.addAll(send(mail));
      }
    }
    return List.copyOf(results);
  }

  /**
   * Sends one mail on the worker pool of Quarkus. Nothing is sent before somebody subscribes.
   *
   * @param mail the mail
   * @return the results, one per recipient; a failure of {@link #send(Mail)} fails the {@code
   *     Uni}
   */
  public Uni<List<SendResult>> sendAsync(Mail mail) {
    return Uni.createFrom()
        .item(() -> send(mail))
        .runSubscriptionOn(Infrastructure.getDefaultWorkerPool());
  }

  /**
   * Turns a Quarkus mail into the email of the SDK, for who wants to change it before the send
   * (a stored template, values for placeholders).
   *
   * <ul>
   *   <li>With one To address the Cc addresses are a real Cc; with several, each To and Cc
   *       address gets a copy of its own, so that nobody gets the mail twice.
   *   <li>An address may carry a name: {@code John <john@example.org>}.
   *   <li>Of several Reply-To addresses the first is used. The bounce address is not sent:
   *       NewsMAN handles the bounces itself.
   *   <li>An inline attachment needs a content id; the HTML refers to it as {@code cid:} and the
   *       id.
   * </ul>
   *
   * @param mail the mail
   * @return the email
   * @throws InvalidArgumentException when the mail is null or a part of it is missing or not
   *     valid
   */
  public Email toEmail(Mail mail) {
    // The sender Quarkus's own mailer uses for a mail that names none.
    String from =
        ConfigProvider.getConfig().getOptionalValue("quarkus.mailer.from", String.class).orElse("");
    return toEmail(mail, from);
  }

  /** Turns the mail into an email; the default sender is used when the mail names none. */
  static Email toEmail(Mail mail, String defaultFrom) {
    if (mail == null) {
      throw new InvalidArgumentException("The mail is null.");
    }
    Email.Builder email = Email.builder();
    String from = Texts.of(mail.getFrom()).isEmpty() ? Texts.of(defaultFrom) : mail.getFrom();
    if (!Texts.of(from).isEmpty()) {
      email.from(address(from));
    }
    List<Recipient> to = new ArrayList<>();
    for (String one : mail.getTo()) {
      Address a = address(one);
      to.add(Recipient.of(a.email(), a.name()));
    }
    List<Address> cc = new ArrayList<>();
    for (String one : mail.getCc()) {
      cc.add(address(one));
    }
    email.toAndCc(to, cc);
    for (String one : mail.getBcc()) {
      email.bcc(address(one).email());
    }
    String replyTo = Texts.of(mail.getReplyTo());
    if (!replyTo.isEmpty()) {
      // Quarkus joins several Reply-To addresses with commas; NewsMAN takes one.
      email.replyTo(address(firstOf(replyTo)));
    }
    email.subject(mail.getSubject()).text(mail.getText()).html(mail.getHtml());
    for (Map.Entry<String, List<String>> header : mail.getHeaders().entrySet()) {
      if (header.getValue() != null && !header.getValue().isEmpty()) {
        email.header(header.getKey(), String.join(", ", header.getValue()));
      }
    }
    for (io.quarkus.mailer.Attachment file : mail.getAttachments()) {
      byte[] content = contentOf(file);
      String cid = contentId(file.getContentId());
      if (file.isInlineAttachment() && !cid.isEmpty()) {
        email.image(InlineImage.of(cid, content, file.getContentType()).withName(file.getName()));
      } else {
        email.attach(Attachment.of(file.getName(), content, file.getContentType()));
      }
    }
    return email.build();
  }

  /** Reads {@code John <john@example.org>} or a bare address. */
  static Address address(String value) {
    String text = Texts.of(value);
    int open = text.lastIndexOf('<');
    if (open >= 0 && text.endsWith(">")) {
      String name = text.substring(0, open).trim();
      if (name.length() >= 2 && name.startsWith("\"") && name.endsWith("\"")) {
        name = name.substring(1, name.length() - 1).replace("\\\"", "\"").replace("\\\\", "\\");
      }
      return Address.of(text.substring(open + 1, text.length() - 1).trim(), name);
    }
    return Address.of(text);
  }

  /** The first address of a list joined by commas; a comma inside a quoted name does not split. */
  private static String firstOf(String list) {
    boolean quoted = false;
    for (int i = 0; i < list.length(); i++) {
      char c = list.charAt(i);
      if (c == '"') {
        quoted = !quoted;
      } else if (c == ',' && !quoted) {
        return list.substring(0, i);
      }
    }
    return list;
  }

  /** The content id without its angle brackets. */
  private static String contentId(String value) {
    String cid = Texts.of(value);
    if (cid.length() >= 2 && cid.startsWith("<") && cid.endsWith(">")) {
      cid = cid.substring(1, cid.length() - 1);
    }
    return cid;
  }

  private static byte[] contentOf(io.quarkus.mailer.Attachment file) {
    if (file.getFile() != null) {
      try {
        return Files.readAllBytes(file.getFile().toPath());
      } catch (IOException e) {
        throw new InvalidArgumentException(
            "The attachment \"" + file.getName() + "\" cannot be read from its file.");
      }
    }
    if (file.getData() == null) {
      return new byte[0];
    }
    Collector collector = new Collector();
    file.getData().subscribe(collector);
    try {
      return collector.done.get();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new InvalidArgumentException(
          "Reading the attachment \"" + file.getName() + "\" was interrupted.");
    } catch (ExecutionException e) {
      throw new InvalidArgumentException(
          "The attachment \"" + file.getName() + "\" cannot be read.");
    }
  }

  /** What the mailer sends through; never the API key. */
  @Override
  public String toString() {
    return "NewsmanMailer{}";
  }

  /** Gathers the bytes a publisher gives. */
  private static final class Collector implements Flow.Subscriber<Byte> {
    final CompletableFuture<byte[]> done = new CompletableFuture<>();
    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

    @Override
    public void onSubscribe(Flow.Subscription subscription) {
      subscription.request(Long.MAX_VALUE);
    }

    @Override
    public void onNext(Byte item) {
      bytes.write(item);
    }

    @Override
    public void onError(Throwable failure) {
      done.completeExceptionally(failure);
    }

    @Override
    public void onComplete() {
      done.complete(bytes.toByteArray());
    }
  }
}
