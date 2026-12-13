package app.newsman.bridge.jakartamail;

import app.newsman.sdk.AuthenticationException;
import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.NewsmanException;
import app.newsman.sdk.message.SendResult;
import app.newsman.sdk.message.TransactionalMailer;
import jakarta.mail.Address;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.URLName;
import jakarta.mail.event.TransportEvent;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.ParseException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.WeakHashMap;
import java.util.function.UnaryOperator;

/**
 * A Jakarta Mail transport that sends through the NewsMAN transactional API instead of SMTP. Its
 * protocol name is {@code newsman}.
 *
 * <pre>{@code
 * Properties props = new Properties();
 * props.setProperty("mail.transport.protocol", "newsman");
 * props.setProperty("mail.transport.protocol.rfc822", "newsman");
 * props.setProperty("mail.newsman.apikey", "1-yourapikey");
 * props.setProperty("mail.newsman.listid", "12345");
 * Session session = Session.getInstance(props);
 *
 * MimeMessage message = new MimeMessage(session);
 * message.setFrom("shop@example.org");
 * message.setRecipients(Message.RecipientType.TO, "john@example.org");
 * message.setSubject("Your order");
 * message.setText("Thank you.");
 * Transport.send(message);
 * }</pre>
 *
 * <p>The settings are read from the properties of the session when the transport connects:
 *
 * <ul>
 *   <li>{@value #API_KEY}: the NewsMAN token, the user id, a dash and the API key;
 *   <li>{@value #USER} and {@value #PASSWORD}: the user id and the API key, in place of the
 *       token. The user and the password given to {@code connect(...)}, or by the {@link
 *       jakarta.mail.Authenticator} of the session, are read the same way and win over the
 *       properties;
 *   <li>{@value #LIST_ID}: required, the list whose SMTP account sends the messages;
 *   <li>{@value #ACCOUNT_ID}: a specific SMTP account, when the list has several;
 *   <li>{@value #ENDPOINT}: another API endpoint;
 *   <li>{@value #TIMEOUT}: how long one call may take, in milliseconds (default 30000);
 *   <li>{@value #MAX_RETRIES}: how many times a call that could not connect is tried again
 *       (default 2);
 *   <li>{@value #CLIENT}: a {@link NewsmanClient} the application already has, put into the
 *       properties as an object; then the credentials, the endpoint, the timeout and the retries
 *       are those of that client.
 * </ul>
 *
 * <p>Connecting makes no network call: there is no connection to open. It only checks that the
 * settings are there. The message is written as MIME and handed to NewsMAN as it is, for the
 * addresses given to {@link #sendMessage(Message, Address[])}; its Bcc header is left out.
 *
 * <p>NewsMAN answers for each recipient. An address NewsMAN took is a valid sent address; one it
 * refused is an invalid address; one it gave no answer for is a valid unsent address. When not
 * every address was taken, {@link #sendMessage(Message, Address[])} throws a {@link
 * SendFailedException} with the three lists. "Taken" means queued by NewsMAN, not delivered.
 *
 * <p>A transport may be kept and used for many messages, by one thread at a time.
 */
public final class NewsmanTransport extends Transport {
  /** The protocol name of the transport: {@value}. */
  public static final String PROTOCOL = "newsman";

  /** The property with the NewsMAN token, the user id, a dash and the API key: {@value}. */
  public static final String API_KEY = "mail.newsman.apikey";

  /** The property with the NewsMAN user id, used with {@link #PASSWORD}: {@value}. */
  public static final String USER = "mail.newsman.user";

  /** The property with the NewsMAN API key, used with {@link #USER}: {@value}. */
  public static final String PASSWORD = "mail.newsman.password";

  /** The property with the list whose SMTP account sends the messages: {@value}. */
  public static final String LIST_ID = "mail.newsman.listid";

  /** The property with a specific SMTP account of the list: {@value}. */
  public static final String ACCOUNT_ID = "mail.newsman.accountid";

  /** The property with another API endpoint: {@value}. */
  public static final String ENDPOINT = "mail.newsman.endpoint";

  /** The property with the time one call may take, in milliseconds: {@value}. */
  public static final String TIMEOUT = "mail.newsman.timeout";

  /** The property with the number of times a failed call is tried again: {@value}. */
  public static final String MAX_RETRIES = "mail.newsman.maxretries";

  /**
   * The property that holds a ready {@link NewsmanClient}: {@value}. Its value is the object
   * itself, so set it with {@code properties.put(NewsmanTransport.CLIENT, client)}.
   */
  public static final String CLIENT = "mail.newsman.client";

  /** The headers that are not sent, as the SMTP transport of Jakarta Mail leaves them out. */
  private static final String[] NOT_SENT = {"Bcc", "Content-Length"};

  private static final Address[] NO_ADDRESS = new Address[0];

  private static final String USER_AGENT = "newsman-bridge-jakarta-mail/" + NewsmanProvider.VERSION;

  /**
   * The client made from the settings of a session, kept so that the transports of the session
   * share its HTTP connections. It goes away with the session.
   */
  private static final Map<Session, SharedClient> CLIENTS =
      Collections.synchronizedMap(new WeakHashMap<>());

  private final NewsmanClient givenClient;
  private UnaryOperator<NewsmanClient.Builder> clientSetup;
  private TransactionalMailer mailer;
  private NewsmanClient client;
  private volatile List<SendResult> lastResults = Collections.emptyList();

  /**
   * Makes the transport. Jakarta Mail calls this: get a transport with {@code
   * session.getTransport("newsman")}.
   *
   * @param session the session whose properties hold the settings
   * @param urlname the URL name of the transport; its user and password, when it has them, are
   *     read as the user id and the API key
   */
  public NewsmanTransport(Session session, URLName urlname) {
    this(session, urlname, null);
  }

  private NewsmanTransport(Session session, URLName urlname, NewsmanClient client) {
    super(session, urlname);
    this.givenClient = client;
  }

  /**
   * Makes a transport that sends with a client the application already has. The list ({@value
   * #LIST_ID}) and the SMTP account are still read from the properties of the session. Connect
   * the transport before it is used:
   *
   * <pre>{@code
   * NewsmanTransport transport = NewsmanTransport.withClient(session, client);
   * transport.connect();
   * transport.sendMessage(message, message.getAllRecipients());
   * transport.close();
   * }</pre>
   *
   * <p>For {@code Transport.send(message)} put the client into the properties of the session
   * instead, under {@value #CLIENT}.
   *
   * @param session the session
   * @param client the client to send with
   * @return the transport, not connected yet
   * @throws IllegalArgumentException when the session or the client is null
   */
  public static NewsmanTransport withClient(Session session, NewsmanClient client) {
    if (session == null || client == null) {
      throw new IllegalArgumentException("withClient needs a session and a client.");
    }
    return new NewsmanTransport(
        session, new URLName(PROTOCOL, null, -1, null, null, null), client);
  }

  /**
   * Reads the settings and gets ready to send. No network call is made.
   *
   * @param host not used
   * @param port not used
   * @param user the NewsMAN user id, when it comes with a password
   * @param password the NewsMAN API key; null to read the credentials from the properties
   * @return true
   * @throws AuthenticationFailedException when the credentials are missing or do not have the
   *     shape of NewsMAN credentials
   * @throws MessagingException when the list is missing or another setting cannot be used
   */
  @Override
  protected boolean protocolConnect(String host, int port, String user, String password)
      throws MessagingException {
    long listId = listId();
    NewsmanClient ready = givenClient != null ? givenClient : clientOfProperties();
    if (ready == null) {
      ready = clientOfSettings(credentials(user, password));
    }
    client = ready;
    mailer = TransactionalMailer.of(ready, listId).withSmtpAccount(text(ACCOUNT_ID));
    return true;
  }

  /**
   * Sends the message through NewsMAN to the addresses given, and only to them: the recipient
   * headers of the message are not read. The message is written as MIME without its Bcc header.
   * The transport listeners are told what became of it.
   *
   * @param message the message, a {@link MimeMessage}
   * @param addresses the addresses to send to, each an {@link InternetAddress}
   * @throws SendFailedException when there is no address, or NewsMAN did not take the message
   *     for every address; it lists the addresses taken (valid sent), refused (invalid) and not
   *     answered for (valid unsent)
   * @throws AuthenticationFailedException when NewsMAN refuses the credentials
   * @throws MessagingException when the message cannot be written or the call fails; its cause
   *     is the exception of the NewsMAN SDK
   * @throws IllegalStateException when the transport is not connected
   */
  @Override
  public synchronized void sendMessage(Message message, Address[] addresses)
      throws MessagingException {
    TransactionalMailer sender = mailer;
    if (!isConnected() || sender == null) {
      throw new IllegalStateException("Not connected");
    }
    lastResults = Collections.emptyList();
    if (!(message instanceof MimeMessage)) {
      throw new MessagingException("NewsMAN can only send MIME messages (MimeMessage).");
    }
    if (addresses == null || addresses.length == 0) {
      throw new SendFailedException("No recipient addresses");
    }
    List<InternetAddress> all = expandGroups(addresses);
    if (all.isEmpty()) {
      // Only empty groups: with no address given, the SDK would read the headers of the message.
      throw new SendFailedException("No recipient addresses");
    }
    Address[] everyone = all.toArray(NO_ADDRESS);

    // One copy per address, whatever its case.
    Map<String, String> recipients = new LinkedHashMap<>();
    for (InternetAddress address : all) {
      String email = emailOf(address);
      recipients.putIfAbsent(email.toLowerCase(Locale.ROOT), email);
    }

    List<SendResult> results;
    try {
      // writeTo saves the changes of a message that was not saved yet.
      ByteArrayOutputStream mime = new ByteArrayOutputStream();
      ((MimeMessage) message).writeTo(mime, NOT_SENT);
      results = sender.sendRaw(mime.toByteArray(), recipients.values().toArray(new String[0]));
    } catch (AuthenticationException e) {
      notifyTransportListeners(
          TransportEvent.MESSAGE_NOT_DELIVERED, NO_ADDRESS, everyone, NO_ADDRESS, message);
      throw new AuthenticationFailedException(
          "NewsMAN refused the credentials: " + e.getMessage(), e);
    } catch (NewsmanException e) {
      notifyTransportListeners(
          TransportEvent.MESSAGE_NOT_DELIVERED, NO_ADDRESS, everyone, NO_ADDRESS, message);
      throw new MessagingException(
          "The message was not sent through NewsMAN: " + e.getMessage(), e);
    } catch (IOException e) {
      notifyTransportListeners(
          TransportEvent.MESSAGE_NOT_DELIVERED, NO_ADDRESS, everyone, NO_ADDRESS, message);
      throw new MessagingException(
          "The message could not be written as MIME: " + e.getMessage(), e);
    } catch (MessagingException e) {
      notifyTransportListeners(
          TransportEvent.MESSAGE_NOT_DELIVERED, NO_ADDRESS, everyone, NO_ADDRESS, message);
      throw e;
    }
    lastResults = results;

    Map<String, SendResult> answers = new LinkedHashMap<>();
    for (SendResult result : results) {
      answers.putIfAbsent(result.email().trim().toLowerCase(Locale.ROOT), result);
    }
    List<Address> sent = new ArrayList<>();
    List<Address> unsent = new ArrayList<>();
    List<Address> invalid = new ArrayList<>();
    List<String> failures = new ArrayList<>();
    for (InternetAddress address : all) {
      String email = emailOf(address);
      SendResult answer = answers.get(email.toLowerCase(Locale.ROOT));
      if (answer == null) {
        unsent.add(address);
        failures.add(email + " (no answer for this address)");
      } else if (answer.status().equalsIgnoreCase("queued")) {
        sent.add(address);
      } else {
        invalid.add(address);
        failures.add(
            email + " (" + (answer.reason().isEmpty() ? answer.status() : answer.reason()) + ")");
      }
    }
    Address[] validSent = sent.toArray(NO_ADDRESS);
    Address[] validUnsent = unsent.toArray(NO_ADDRESS);
    Address[] refused = invalid.toArray(NO_ADDRESS);

    if (failures.isEmpty()) {
      notifyTransportListeners(
          TransportEvent.MESSAGE_DELIVERED, validSent, validUnsent, refused, message);
      return;
    }
    notifyTransportListeners(
        sent.isEmpty()
            ? TransportEvent.MESSAGE_NOT_DELIVERED
            : TransportEvent.MESSAGE_PARTIALLY_DELIVERED,
        validSent,
        validUnsent,
        refused,
        message);
    throw new SendFailedException(
        "NewsMAN did not take the message for "
            + failures.size()
            + " of "
            + all.size()
            + " recipients: "
            + String.join(", ", failures)
            + ".",
        null,
        validSent,
        validUnsent,
        refused);
  }

  /**
   * Forgets the settings read by {@code connect}. The transport can be connected again.
   *
   * @throws MessagingException never; declared by Jakarta Mail
   */
  @Override
  public synchronized void close() throws MessagingException {
    mailer = null;
    client = null;
    super.close();
  }

  /**
   * What NewsMAN answered for the last message sent with this transport: for each recipient
   * whether the message was queued, the reason when it was not, and the send id that the history
   * and the webhook events of NewsMAN carry.
   *
   * @return one result per recipient; empty before the first message and after a failed call.
   *     The list cannot be changed.
   */
  public List<SendResult> lastResults() {
    return lastResults;
  }

  /** The list and the SMTP account the transport sends through; never the API key. */
  @Override
  public String toString() {
    return "NewsmanTransport{listId: "
        + text(LIST_ID)
        + ", accountId: "
        + text(ACCOUNT_ID)
        + ", connected: "
        + isConnected()
        + "}";
  }

  /** The client the transport sends with while it is connected; for the tests. */
  synchronized NewsmanClient client() {
    return client;
  }

  /**
   * Changes the builder of the client made from the settings; for the tests, which put the mock
   * API in place of the network. Such a client is not shared.
   */
  synchronized void clientSetup(UnaryOperator<NewsmanClient.Builder> setup) {
    this.clientSetup = setup;
  }

  /** The list id, which NewsMAN gives as a number. */
  private long listId() throws MessagingException {
    String value = text(LIST_ID);
    if (value.isEmpty()) {
      throw new MessagingException(
          LIST_ID
              + " is missing: set it to the id of the NewsMAN list whose SMTP account sends the"
              + " messages.");
    }
    try {
      long id = Long.parseLong(value);
      if (id > 0) {
        return id;
      }
    } catch (NumberFormatException e) {
      // refused below
    }
    throw new MessagingException(LIST_ID + " must be the numeric id of a NewsMAN list.");
  }

  /** The client put into the properties as an object, or null. */
  private NewsmanClient clientOfProperties() throws MessagingException {
    Object value = session.getProperties().get(CLIENT);
    if (value == null) {
      return null;
    }
    if (!(value instanceof NewsmanClient)) {
      throw new MessagingException(
          CLIENT + " must hold a NewsmanClient object: set it with properties.put(...).");
    }
    return (NewsmanClient) value;
  }

  /** Where the credentials come from and the token they make. */
  private static final class Credentials {
    final String token;
    final String wrongShape;

    Credentials(String token, String wrongShape) {
      this.token = token;
      this.wrongShape = wrongShape;
    }
  }

  /**
   * The credentials: those given to connect (or by the Authenticator) first, then the token
   * property, then the user and password properties.
   */
  private Credentials credentials(String user, String password)
      throws AuthenticationFailedException {
    if (password != null && !password.trim().isEmpty()) {
      return new Credentials(
          (user == null ? "" : user.trim()) + "-" + password.trim(),
          "The user and the password given to the transport are not NewsMAN credentials: the"
              + " user must be the numeric user id and the password the API key.");
    }
    String token = text(API_KEY);
    if (!token.isEmpty()) {
      return new Credentials(
          token, API_KEY + " must be the numeric user id and the API key joined by a dash.");
    }
    String apiKey = text(PASSWORD);
    if (!apiKey.isEmpty()) {
      return new Credentials(
          text(USER) + "-" + apiKey,
          USER + " must be the numeric user id and " + PASSWORD + " the API key.");
    }
    throw new AuthenticationFailedException(
        "The NewsMAN credentials are missing: set "
            + API_KEY
            + " (the user id, a dash and the API key), or "
            + USER
            + " and "
            + PASSWORD
            + ", or give the user id and the API key to connect().");
  }

  /** The client made from the settings; the transports of a session share it. */
  private NewsmanClient clientOfSettings(Credentials credentials) throws MessagingException {
    String endpoint = text(ENDPOINT);
    String timeout = text(TIMEOUT);
    String maxRetries = text(MAX_RETRIES);
    List<String> settings = Arrays.asList(credentials.token, endpoint, timeout, maxRetries);
    if (clientSetup == null) {
      SharedClient shared = CLIENTS.get(session);
      if (shared != null && shared.settings.equals(settings)) {
        return shared.client;
      }
    }

    NewsmanClient.Builder builder;
    try {
      builder = NewsmanClient.builder(credentials.token);
    } catch (InvalidArgumentException e) {
      throw new AuthenticationFailedException(credentials.wrongShape, e);
    }
    builder.userAgentSuffix(USER_AGENT);
    if (!endpoint.isEmpty()) {
      try {
        builder.endpoint(endpoint);
      } catch (InvalidArgumentException e) {
        throw new MessagingException(ENDPOINT + " cannot be used: " + e.getMessage(), e);
      }
    }
    if (!timeout.isEmpty()) {
      builder.timeout(
          Duration.ofMillis(
              whole(timeout, 1, TIMEOUT + " must be a whole number of milliseconds above zero.")));
    }
    if (!maxRetries.isEmpty()) {
      builder.maxRetries(
          (int) whole(maxRetries, 0, MAX_RETRIES + " must be a whole number, zero or more."));
    }
    if (clientSetup != null) {
      return clientSetup.apply(builder).build();
    }
    NewsmanClient made = builder.build();
    CLIENTS.put(session, new SharedClient(settings, made));
    return made;
  }

  /** The settings a shared client was made from, and the client. */
  private static final class SharedClient {
    final List<String> settings;
    final NewsmanClient client;

    SharedClient(List<String> settings, NewsmanClient client) {
      this.settings = settings;
      this.client = client;
    }
  }

  private static long whole(String value, long least, String refusal) throws MessagingException {
    try {
      long number = Long.parseLong(value);
      if (number >= least && number <= Integer.MAX_VALUE) {
        return number;
      }
    } catch (NumberFormatException e) {
      // refused below
    }
    throw new MessagingException(refusal);
  }

  /** A setting as trimmed text; empty when it is not set. A number put as an object is read. */
  private String text(String name) {
    Properties properties = session.getProperties();
    String value = properties.getProperty(name);
    if (value == null) {
      Object object = properties.get(name);
      if (object instanceof Number) {
        value = object.toString();
      }
    }
    return value == null ? "" : value.trim();
  }

  private static String emailOf(InternetAddress address) {
    String email = address.getAddress();
    return email == null ? "" : email.trim();
  }

  /** The addresses, with every group address replaced by its members, as SMTP does. */
  private static List<InternetAddress> expandGroups(Address[] addresses)
      throws MessagingException {
    List<InternetAddress> all = new ArrayList<>(addresses.length);
    for (Address address : addresses) {
      if (!(address instanceof InternetAddress)) {
        throw new MessagingException(address + " is not an InternetAddress");
      }
      InternetAddress internet = (InternetAddress) address;
      InternetAddress[] members = null;
      if (internet.isGroup()) {
        try {
          members = internet.getGroup(true);
        } catch (ParseException e) {
          members = null;
        }
      }
      if (members == null) {
        all.add(internet);
      } else {
        all.addAll(Arrays.asList(members));
      }
    }
    return all;
  }
}
