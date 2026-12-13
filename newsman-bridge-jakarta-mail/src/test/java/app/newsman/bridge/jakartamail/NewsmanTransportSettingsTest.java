package app.newsman.bridge.jakartamail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.TransportException;
import app.newsman.sdk.testing.MockApi;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.Authenticator;
import jakarta.mail.MessagingException;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Provider;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.time.Duration;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;

class NewsmanTransportSettingsTest {
  private static final String KEY = "s3cretKey9";

  private final MockApi api = new MockApi();

  /** Properties with the list only: the credentials are those of each test. */
  private static Properties listOnly() {
    Properties props = new Properties();
    props.setProperty("mail.newsman.listid", "12345");
    return props;
  }

  /** A transport whose client is made from the settings and talks to the mock API. */
  private NewsmanTransport transport(Session session) throws MessagingException {
    NewsmanTransport transport = (NewsmanTransport) session.getTransport("newsman");
    transport.clientSetup(builder -> builder.transport(api).sleeper(duration -> {}));
    return transport;
  }

  private void send(NewsmanTransport transport, Session session) throws MessagingException {
    MimeMessage message = Support.message(session);
    transport.sendMessage(message, message.getAllRecipients());
  }

  @Test
  void jakartaMailFindsTheTransportByItsProtocolName() throws Exception {
    Session session = Session.getInstance(new Properties());

    Provider provider = session.getProvider("newsman");

    assertEquals(Provider.Type.TRANSPORT, provider.getType());
    assertEquals(NewsmanTransport.class.getName(), provider.getClassName());
    assertEquals("NewsMAN", provider.getVendor());
    assertEquals(System.getProperty("bridge.version"), provider.getVersion());
    assertInstanceOf(NewsmanTransport.class, session.getTransport("newsman"));
    assertInstanceOf(
        NewsmanTransport.class, session.getTransport(new jakarta.mail.URLName("newsman:")));
  }

  @Test
  void theBridgeRunsAsANamedModuleAndOnTheClassPath() throws Exception {
    // The build runs the tests both ways and says which one this is.
    boolean named = Boolean.parseBoolean(System.getProperty("bridge.namedModule"));
    Module module = NewsmanTransport.class.getModule();

    assertEquals(named, module.isNamed());
    if (named) {
      assertEquals("app.newsman.bridge.jakartamail", module.getName());
    }
    assertInstanceOf(
        NewsmanTransport.class, Session.getInstance(new Properties()).getTransport("newsman"));
  }

  @Test
  void theSessionPropertiesChooseTheTransport() throws Exception {
    Properties props = new Properties();
    props.setProperty("mail.transport.protocol", "newsman");
    Session session = Session.getInstance(props);
    InternetAddress address = new InternetAddress("john@example.org");

    assertInstanceOf(NewsmanTransport.class, session.getTransport());
    // Transport.send(message) picks the transport by the type of the address, not by
    // mail.transport.protocol: without the rfc822 property it stays SMTP.
    assertEquals(
        "org.eclipse.angus.mail.smtp.SMTPTransport",
        session.getTransport(address).getClass().getName());

    props.setProperty("mail.transport.protocol.rfc822", "newsman");
    assertInstanceOf(NewsmanTransport.class, Session.getInstance(props).getTransport(address));
  }

  @Test
  void theStaticSendGoesThroughNewsmanWithSettingsOnly() throws Exception {
    api.reply(List.of(Support.queued("john@example.org")));
    Session session = Support.session(api);

    Transport.send(Support.message(session));

    assertEquals("transactional.messageSendRaw", api.lastRequest().operation());
  }

  @Test
  void theTokenPropertyIsTheAuthorizationOfTheCalls() throws Exception {
    api.reply(List.of(Support.queued("john@example.org")));
    Properties props = listOnly();
    props.setProperty("mail.newsman.apikey", " 7-" + KEY + " ");
    Session session = Session.getInstance(props);
    NewsmanTransport transport = transport(session);

    transport.connect();
    send(transport, session);

    assertEquals("Bearer 7-" + KEY, api.lastRequest().header("Authorization"));
    assertTrue(
        api.lastRequest().header("User-Agent").endsWith(" newsman-bridge-jakarta-mail/1.0.0"),
        api.lastRequest().header("User-Agent"));
    assertTrue(api.lastRequest().url().startsWith("https://api.newsman.app/v2/"));
    assertEquals(Duration.ofSeconds(30), api.lastRequest().timeout());
  }

  @Test
  void theUserAndPasswordPropertiesAreTheUserIdAndTheApiKey() throws Exception {
    api.reply(List.of(Support.queued("john@example.org")));
    Properties props = listOnly();
    props.setProperty("mail.newsman.user", "7");
    props.setProperty("mail.newsman.password", KEY);
    Session session = Session.getInstance(props);
    NewsmanTransport transport = transport(session);

    transport.connect();
    send(transport, session);

    assertEquals("Bearer 7-" + KEY, api.lastRequest().header("Authorization"));
  }

  @Test
  void theUserAndPasswordGivenToConnectWinOverTheProperties() throws Exception {
    api.reply(List.of(Support.queued("john@example.org")));
    Properties props = listOnly();
    props.setProperty("mail.newsman.apikey", "7-" + KEY);
    Session session = Session.getInstance(props);
    NewsmanTransport transport = transport(session);

    transport.connect("8", "otherKey");
    send(transport, session);

    assertEquals("Bearer 8-otherKey", api.lastRequest().header("Authorization"));
  }

  @Test
  void theAuthenticatorOfTheSessionGivesTheUserIdAndTheApiKey() throws Exception {
    api.reply(List.of(Support.queued("john@example.org")));
    Session session =
        Session.getInstance(
            listOnly(),
            new Authenticator() {
              @Override
              protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication("7", KEY);
              }
            });
    NewsmanTransport transport = transport(session);

    transport.connect();
    send(transport, session);

    assertEquals("Bearer 7-" + KEY, api.lastRequest().header("Authorization"));
  }

  @Test
  void theListAndTheSmtpAccountAreSentWithEveryMessage() throws Exception {
    api.reply(List.of(Support.queued("john@example.org")));
    Properties props = Support.properties(api);
    props.put("mail.newsman.listid", 67890);
    props.setProperty("mail.newsman.accountid", "smtp-2");
    Session session = Session.getInstance(props);

    Transport.send(Support.message(session));

    assertEquals("67890", String.valueOf(api.lastRequest().param("list_id")));
    assertEquals("smtp-2", api.lastRequest().param("account_id"));
  }

  @Test
  void theEndpointAndTheTimeoutAreThoseOfTheSettings() throws Exception {
    api.reply(List.of(Support.queued("john@example.org")));
    Properties props = listOnly();
    props.setProperty("mail.newsman.apikey", "7-" + KEY);
    props.setProperty("mail.newsman.endpoint", "https://api.example.org/v2");
    props.setProperty("mail.newsman.timeout", "1500");
    Session session = Session.getInstance(props);
    NewsmanTransport transport = transport(session);

    transport.connect();
    send(transport, session);

    assertEquals(
        "https://api.example.org/v2/transactional/messageSendRaw", api.lastRequest().url());
    assertEquals(Duration.ofMillis(1500), api.lastRequest().timeout());
  }

  @Test
  void aCallThatCouldNotConnectIsTriedAgainAsManyTimesAsTheSettingSays() throws Exception {
    TransportException refused =
        new TransportException("Connection refused.", TransportException.CONNECT, true, null);
    Properties props = listOnly();
    props.setProperty("mail.newsman.apikey", "7-" + KEY);
    Session session = Session.getInstance(props);

    api.failWith(refused).failWith(refused).failWith(refused);
    NewsmanTransport byDefault = transport(session);
    byDefault.connect();
    MessagingException failure =
        assertThrows(MessagingException.class, () -> send(byDefault, session));
    assertSame(refused, failure.getCause());
    assertEquals(3, api.requests().size(), "two retries by default");

    props.setProperty("mail.newsman.maxretries", "0");
    api.failWith(refused);
    NewsmanTransport noRetry = transport(session);
    noRetry.connect();
    assertThrows(MessagingException.class, () -> send(noRetry, session));
    assertEquals(4, api.requests().size());

    props.setProperty("mail.newsman.maxretries", "1");
    api.failWith(refused).reply(List.of(Support.queued("john@example.org")));
    NewsmanTransport oneRetry = transport(session);
    oneRetry.connect();
    send(oneRetry, session);
    assertEquals(6, api.requests().size());
  }

  @Test
  void aReadyClientIsUsedAsItIsFromThePropertiesOrFromTheFactory() throws Exception {
    api.always(request -> List.of(Support.queued("john@example.org")));
    NewsmanClient client = api.clientBuilder().timeout(Duration.ofSeconds(4)).build();
    Properties props = listOnly();
    // The other settings do not change a client that is handed over.
    props.setProperty("mail.newsman.apikey", "7-" + KEY);
    props.setProperty("mail.newsman.timeout", "1500");
    Session session = Session.getInstance(props);

    NewsmanTransport made = NewsmanTransport.withClient(session, client);
    assertFalse(made.isConnected());
    made.connect();
    assertSame(client, made.client());
    send(made, session);
    made.close();
    assertEquals("Bearer " + MockApi.TOKEN, api.lastRequest().header("Authorization"));
    assertEquals(Duration.ofSeconds(4), api.lastRequest().timeout());

    props.put("mail.newsman.client", client);
    NewsmanTransport found = (NewsmanTransport) session.getTransport("newsman");
    found.connect();
    assertSame(client, found.client());

    assertThrows(
        IllegalArgumentException.class, () -> NewsmanTransport.withClient(session, null));
    assertThrows(IllegalArgumentException.class, () -> NewsmanTransport.withClient(null, client));
  }

  @Test
  void theTransportsOfASessionShareOneClientUntilASettingChanges() throws Exception {
    Properties props = listOnly();
    props.setProperty("mail.newsman.apikey", "7-" + KEY);
    Session session = Session.getInstance(props);
    NewsmanTransport first = (NewsmanTransport) session.getTransport("newsman");
    NewsmanTransport second = (NewsmanTransport) session.getTransport("newsman");
    first.connect();
    second.connect();

    assertSame(first.client(), second.client());
    assertEquals("7", first.client().userId());

    NewsmanClient before = first.client();
    first.close();
    assertEquals(null, first.client());
    props.setProperty("mail.newsman.timeout", "2000");
    first.connect();
    assertNotSame(before, first.client());
    assertEquals(Duration.ofSeconds(2), first.client().timeout());

    NewsmanTransport other =
        (NewsmanTransport) Session.getInstance(props).getTransport("newsman");
    other.connect();
    assertNotSame(first.client(), other.client(), "another session has its own client");
  }

  @Test
  void aMissingListIsRefusedWhenTheTransportConnects() throws Exception {
    Properties props = new Properties();
    props.setProperty("mail.newsman.apikey", "7-" + KEY);
    Session session = Session.getInstance(props);
    Transport transport = session.getTransport("newsman");

    MessagingException failure = assertThrows(MessagingException.class, transport::connect);

    assertEquals(
        "mail.newsman.listid is missing: set it to the id of the NewsMAN list whose SMTP account"
            + " sends the messages.",
        failure.getMessage());
    assertFalse(transport.isConnected());

    props.setProperty("mail.newsman.listid", "main");
    failure = assertThrows(MessagingException.class, transport::connect);
    assertEquals(
        "mail.newsman.listid must be the numeric id of a NewsMAN list.", failure.getMessage());
  }

  @Test
  void missingCredentialsAreRefusedWhenTheTransportConnects() throws Exception {
    Session session = Session.getInstance(listOnly());
    Transport transport = session.getTransport("newsman");

    AuthenticationFailedException failure =
        assertThrows(AuthenticationFailedException.class, transport::connect);

    assertEquals(
        "The NewsMAN credentials are missing: set mail.newsman.apikey (the user id, a dash and"
            + " the API key), or mail.newsman.user and mail.newsman.password, or give the user"
            + " id and the API key to connect().",
        failure.getMessage());
    assertFalse(transport.isConnected());
    assertTrue(api.requests().isEmpty());
  }

  @Test
  void credentialsOfAnotherShapeAreRefusedWithoutShowingThem() throws Exception {
    Properties props = listOnly();
    props.setProperty("mail.newsman.apikey", KEY);
    Session session = Session.getInstance(props);

    AuthenticationFailedException failure =
        assertThrows(
            AuthenticationFailedException.class, () -> session.getTransport("newsman").connect());
    assertEquals(
        "mail.newsman.apikey must be the numeric user id and the API key joined by a dash.",
        failure.getMessage());
    assertFalse(Support.allMessages(failure).contains(KEY));

    props.remove("mail.newsman.apikey");
    props.setProperty("mail.newsman.user", "shop");
    props.setProperty("mail.newsman.password", KEY);
    failure =
        assertThrows(
            AuthenticationFailedException.class, () -> session.getTransport("newsman").connect());
    assertEquals(
        "mail.newsman.user must be the numeric user id and mail.newsman.password the API key.",
        failure.getMessage());
    assertFalse(Support.allMessages(failure).contains(KEY));

    failure =
        assertThrows(
            AuthenticationFailedException.class,
            () -> session.getTransport("newsman").connect("smtp-user", KEY));
    assertTrue(failure.getMessage().startsWith("The user and the password given to the"));
    assertFalse(Support.allMessages(failure).contains(KEY));
  }

  @Test
  void settingsThatCannotBeUsedAreRefusedWithTheirName() throws Exception {
    String[][] wrong = {
      {"mail.newsman.timeout", "soon"},
      {"mail.newsman.timeout", "0"},
      {"mail.newsman.maxretries", "-1"},
      {"mail.newsman.maxretries", "many"},
      {"mail.newsman.endpoint", "http://api.example.org/v2"},
      {"mail.newsman.endpoint", "api.example.org"},
    };
    for (String[] setting : wrong) {
      Properties props = listOnly();
      props.setProperty("mail.newsman.apikey", "7-" + KEY);
      props.setProperty(setting[0], setting[1]);
      Transport transport = Session.getInstance(props).getTransport("newsman");

      MessagingException failure = assertThrows(MessagingException.class, transport::connect);

      assertTrue(failure.getMessage().startsWith(setting[0] + " "), failure.getMessage());
      assertFalse(failure instanceof AuthenticationFailedException, failure.getMessage());
      assertFalse(transport.isConnected());
    }

    Properties props = listOnly();
    props.put("mail.newsman.client", "not a client");
    Transport transport = Session.getInstance(props).getTransport("newsman");
    MessagingException failure = assertThrows(MessagingException.class, transport::connect);
    assertTrue(failure.getMessage().startsWith("mail.newsman.client must hold"));
  }

  @Test
  void theKeyIsNeverInAnExceptionMessageOrInTheTextOfTheTransport() throws Exception {
    Properties props = listOnly();
    props.setProperty("mail.newsman.apikey", "7-" + KEY);
    props.setProperty("mail.newsman.accountid", "smtp-2");
    Session session = Session.getInstance(props);
    NewsmanTransport transport = transport(session);
    transport.connect("7", KEY);

    assertEquals(
        "NewsmanTransport{listId: 12345, accountId: smtp-2, connected: true}",
        transport.toString());
    assertFalse(String.valueOf(transport.getURLName()).contains(KEY));

    api.replyError(403, "Invalid API Key");
    MessagingException wrongKey =
        assertThrows(AuthenticationFailedException.class, () -> send(transport, session));
    assertFalse(Support.allMessages(wrongKey).contains(KEY), Support.allMessages(wrongKey));

    api.replyError(500, "Internal error");
    MessagingException apiError =
        assertThrows(MessagingException.class, () -> send(transport, session));
    assertFalse(Support.allMessages(apiError).contains(KEY), Support.allMessages(apiError));

    api.fail();
    MessagingException network =
        assertThrows(MessagingException.class, () -> send(transport, session));
    assertFalse(Support.allMessages(network).contains(KEY), Support.allMessages(network));

    api.reply(List.of(Support.rejected("john@example.org", "bounced")));
    MessagingException refused =
        assertThrows(MessagingException.class, () -> send(transport, session));
    assertFalse(Support.allMessages(refused).contains(KEY), Support.allMessages(refused));

    transport.close();
    assertFalse(transport.toString().contains(KEY));
  }
}
