package app.newsman.bridge.micronaut;

import app.newsman.sdk.NewsmanException;
import app.newsman.sdk.message.SendResult;
import app.newsman.sdk.message.TransactionalMailer;
import io.micronaut.context.annotation.Requires;
import io.micronaut.email.AbstractTransactionalEmailSender;
import io.micronaut.email.Email;
import io.micronaut.email.EmailException;
import io.micronaut.email.TransactionalEmailSender;
import io.micronaut.scheduling.TaskExecutors;
import jakarta.inject.Named;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

/**
 * Sends the emails of Micronaut Email through the NewsMAN transactional API. It is the sender
 * named {@code newsman}, on when {@code newsman.mail.enabled} is true and the API key and the
 * list are set.
 *
 * <pre>{@code
 * @Singleton
 * class Welcome {
 *   private final EmailSender<?, ?> emailSender;
 *
 *   Welcome(EmailSender<?, ?> emailSender) {
 *     this.emailSender = emailSender;
 *   }
 *
 *   void send(String address) {
 *     emailSender.send(Email.builder()
 *         .from("shop@example.org")
 *         .to(address)
 *         .subject("Welcome")
 *         .body("<p>Hello.</p>", "Hello."));
 *   }
 * }
 * }</pre>
 *
 * <p>The answer is one {@link SendResult} per recipient: {@code queued} means NewsMAN took the
 * message (not that it was delivered), {@code rejected} that it did not, with the reason in the
 * result; no exception is thrown for a rejected recipient. A failed call is an {@link
 * EmailException} whose cause is the exception of the SDK; its message never holds the API key.
 *
 * <p>The request the second parameter of {@link #send(Email, Consumer)} gets is the builder of
 * the NewsMAN email, for what Micronaut Email has no word for:
 *
 * <pre>{@code
 * EmailSender<app.newsman.sdk.message.Email.Builder, List<SendResult>> sender = ...;
 * sender.send(email, request -> request.header("X-Order", "1042").param("name", "Ana"));
 * }</pre>
 *
 * <p>The sender cannot be changed and is safe for use by many threads at once.
 */
@Singleton
@Named(NewsmanEmailSender.NAME)
@Requires(classes = TransactionalEmailSender.class)
@Requires(property = "newsman.mail.enabled", value = "true")
@Requires(beans = {TransactionalMailer.class, NewsmanEmailComposer.class})
public final class NewsmanEmailSender
    extends AbstractTransactionalEmailSender<
        app.newsman.sdk.message.Email.Builder, List<SendResult>> {
  /** The name of the sender. */
  public static final String NAME = "newsman";

  private final TransactionalMailer mailer;
  private final NewsmanEmailComposer composer;

  /**
   * Makes the sender.
   *
   * @param executorService where {@code sendAsync} runs: Micronaut's I/O executor
   * @param mailer the mailer of the SDK
   * @param composer what turns a Micronaut email into a NewsMAN email
   */
  public NewsmanEmailSender(
      @Named(TaskExecutors.IO) ExecutorService executorService,
      TransactionalMailer mailer,
      NewsmanEmailComposer composer) {
    super(executorService);
    this.mailer = mailer;
    this.composer = composer;
  }

  /**
   * The name of the sender.
   *
   * @return "newsman"
   */
  @Override
  public String getName() {
    return NAME;
  }

  /**
   * Sends an email through NewsMAN.
   *
   * @param email the email
   * @param emailRequest changes the NewsMAN email before it is built and sent
   * @return one result per recipient; the list cannot be changed
   * @throws EmailException when the email cannot be sent as it is (no recipient, no body, an
   *     address that is not one) or the call fails
   */
  @Override
  public List<SendResult> send(
      Email email, Consumer<app.newsman.sdk.message.Email.Builder> emailRequest)
      throws EmailException {
    app.newsman.sdk.message.Email.Builder request = composer.compose(email);
    try {
      if (emailRequest != null) {
        emailRequest.accept(request);
      }
      return mailer.send(request.build());
    } catch (NewsmanException e) {
      // The messages of the SDK never hold the key.
      throw new EmailException(e);
    }
  }

  /** What the sender sends through; never the API key. */
  @Override
  public String toString() {
    return "NewsmanEmailSender{" + mailer + "}";
  }
}
