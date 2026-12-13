# NewsMAN transport for Jakarta Mail

A [Jakarta Mail](https://jakarta.ee/specifications/mail/) transport that sends through the
NewsMAN transactional API instead of SMTP. Its protocol name is `newsman`. Code that already
sends with Jakarta Mail goes through NewsMAN by changing settings: no code changes.

It is built on the [NewsMAN SDK for Java](https://github.com/Newsman/newsman-sdk-java).

## Install

Maven:

```xml
<dependency>
  <groupId>app.newsman</groupId>
  <artifactId>newsman-bridge-jakarta-mail</artifactId>
  <version>1.0.0</version>
</dependency>
```

Gradle:

```groovy
implementation 'app.newsman:newsman-bridge-jakarta-mail:1.0.0'
```

Until version 1.0.0 is on Maven Central, build it from the source: see
[Until the artifacts are on Maven Central](../README.md#until-the-artifacts-are-on-maven-central).

The NewsMAN SDK comes with it. Jakarta Mail does not: the application keeps its own Jakarta
Mail API and implementation (for example `org.eclipse.angus:angus-mail`).

Jakarta Mail finds the transport by itself once the jar is there. On the module path the module
is `app.newsman.bridge.jakartamail`.

## Send with settings only

```java
Properties props = new Properties();
props.setProperty("mail.transport.protocol", "newsman");
props.setProperty("mail.transport.protocol.rfc822", "newsman");
props.setProperty("mail.newsman.apikey", "1-yourapikey");
props.setProperty("mail.newsman.listid", "12345");
Session session = Session.getInstance(props);

MimeMessage message = new MimeMessage(session);
message.setFrom("shop@example.org");
message.setRecipients(Message.RecipientType.TO, "john@example.org");
message.setSubject("Your order");
message.setText("Thank you.");

Transport.send(message);
```

Set both protocol properties. `session.getTransport()` reads `mail.transport.protocol`.
`Transport.send(message)` does not: it picks the transport by the type of the address, so it
reads `mail.transport.protocol.rfc822`. Without that one, `Transport.send` still uses SMTP.

## Settings

All are properties of the Jakarta Mail session.

| Property | Meaning |
| --- | --- |
| `mail.newsman.apikey` | The NewsMAN token: the user id, a dash and the API key, for example `1-yourapikey`. |
| `mail.newsman.user`, `mail.newsman.password` | The user id and the API key, in place of the token. |
| `mail.newsman.listid` | Required. The id of the list whose SMTP account sends the messages. |
| `mail.newsman.accountid` | Optional. A specific SMTP account, when the list has several. |
| `mail.newsman.endpoint` | Optional. Another API endpoint. Default `https://api.newsman.app/v2/`. |
| `mail.newsman.timeout` | Optional. How long one call may take, in milliseconds. Default `30000`. |
| `mail.newsman.maxretries` | Optional. How many times a call that could not connect is tried again. Default `2`; `0` turns it off. |
| `mail.newsman.client` | Optional. A `NewsmanClient` object the application already has (see below). |

The credentials can also be given the Jakarta Mail way, as a user and a password. The user is
the user id, the password is the API key:

```java
Transport.send(message, "1", "yourapikey");

// or
Transport transport = session.getTransport("newsman");
transport.connect("1", "yourapikey");

// or with the Authenticator of the session
Session session = Session.getInstance(props, new Authenticator() {
  @Override
  protected PasswordAuthentication getPasswordAuthentication() {
    return new PasswordAuthentication("1", "yourapikey");
  }
});
```

A user and a password given to `connect` win over the properties. The Authenticator is asked
only when the properties hold no credentials.

Connecting makes no network call: there is no connection to open. It checks the settings. A
missing `mail.newsman.listid` or a setting that cannot be used is a `MessagingException` that
names the property. Missing credentials are an `AuthenticationFailedException`.

## What is sent

- The message is written as MIME and handed to NewsMAN as it is. Attachments, inline images,
  the text alternative, Reply-To and custom headers arrive as the application made them.
- The message goes to the addresses given to `sendMessage` (`Transport.send(message)` gives all
  of To, Cc and Bcc). The Bcc header is left out of what is sent, so the other recipients do
  not see the hidden ones.
- An address given twice gets one copy. A group address is sent to its members.
- The message must be a `MimeMessage` and its MIME text must be ASCII or UTF-8. Jakarta Mail
  encodes other text by itself, unless a part is forced to `8bit` in another charset.
- The sender address must be on a domain the SMTP account of the list may use.

## The outcome

NewsMAN answers for each recipient. "Queued" means NewsMAN took the message, not that it was
delivered.

| What happened | What the application gets |
| --- | --- |
| Every address was queued | Nothing is thrown. Listeners get `messageDelivered`. |
| Some addresses were refused | `SendFailedException`. Listeners get `messagePartiallyDelivered`. |
| No address was queued | `SendFailedException`. Listeners get `messageNotDelivered`. |
| NewsMAN refused the key | `AuthenticationFailedException`; the cause is the SDK's `AuthenticationException`. |
| Another API error, or a network failure | `MessagingException`; the cause is the SDK exception (`ApiException`, `TransportException`, ...). Listeners get `messageNotDelivered`. |

In a `SendFailedException` and in a `TransportEvent`:

- `getValidSentAddresses()`: the addresses NewsMAN queued the message for;
- `getInvalidAddresses()`: the addresses NewsMAN refused (unsubscribed, bounced before, ...);
  the reason is in the message of the exception;
- `getValidUnsentAddresses()`: the addresses NewsMAN gave no answer for.

A send that failed after the request left is not repeated, so a message is not sent twice.
The API key is never in an exception message or in `toString()`.

The send ids, which the history and the webhook events of NewsMAN carry, are on the transport:

```java
NewsmanTransport transport = (NewsmanTransport) session.getTransport("newsman");
transport.connect();
try {
  transport.sendMessage(message, message.getAllRecipients());
  for (SendResult result : transport.lastResults()) {
    System.out.println(result.email() + " " + result.status() + " " + result.sendId());
  }
} finally {
  transport.close();
}
```

A transport can be kept and used for many messages, by one thread at a time. After `close()`
it can be connected again. The transports of one session share one HTTP client, so
`Transport.send` does not open a new connection for every message.

## Use a client you already have

Put the client into the properties as an object. The credentials, the endpoint, the timeout
and the retries are then those of the client; the list is still read from the properties.

```java
NewsmanClient client = NewsmanClient.builder("1-yourapikey")
    .timeout(Duration.ofSeconds(10))
    .logger(System.getLogger("newsman"))
    .build();

Properties props = new Properties();
props.setProperty("mail.transport.protocol.rfc822", "newsman");
props.setProperty("mail.newsman.listid", "12345");
props.put(NewsmanTransport.CLIENT, client);   // put, not setProperty: the value is an object
Session session = Session.getInstance(props);
```

Or make the transport yourself:

```java
NewsmanTransport transport = NewsmanTransport.withClient(session, client);
transport.connect();
transport.sendMessage(message, message.getAllRecipients());
transport.close();
```

## Spring

Spring's `JavaMailSenderImpl` sends through the transport when its protocol is `newsman`. In a
Spring Boot application that is settings only:

```properties
spring.mail.protocol=newsman
spring.mail.host=api.newsman.app
spring.mail.properties.mail.newsman.apikey=1-yourapikey
spring.mail.properties.mail.newsman.listid=12345
```

`spring.mail.username` and `spring.mail.password` can hold the user id and the API key in
place of `mail.newsman.apikey`. Spring Boot makes its mail sender only when `spring.mail.host`
is set; the transport does not use the value. An address NewsMAN refuses comes as Spring's
`MailSendException`, with the `SendFailedException` in `getFailedMessages()`.

Without Spring Boot:

```java
JavaMailSenderImpl sender = new JavaMailSenderImpl();
sender.setProtocol("newsman");
sender.getJavaMailProperties().setProperty("mail.newsman.apikey", "1-yourapikey");
sender.getJavaMailProperties().setProperty("mail.newsman.listid", "12345");
```

For more than a mail sender in a Spring Boot application (webhooks, subscribers, orders), see
the Spring Boot bridge in [newsman-bridges-java](https://github.com/Newsman/newsman-bridges-java).

## Test an application that uses it

The SDK has a stand-in for the NewsMAN API. Give its client to the session and nothing leaves
the machine:

```java
MockApi api = new MockApi();
api.reply(List.of(Map.of("email", "john@example.org", "status", "queued", "send_id", "abc")));

Properties props = new Properties();
props.setProperty("mail.transport.protocol.rfc822", "newsman");
props.setProperty("mail.newsman.listid", "12345");
props.put(NewsmanTransport.CLIENT, api.client());
Session session = Session.getInstance(props);

// ... the code under test sends with this session ...

RecordedRequest request = api.lastRequest();
// request.operation()            "transactional.messageSendRaw"
// request.param("recipients")    [john@example.org]
// request.param("mime_message")  the MIME text that was sent
```

Queue one answer per message sent. `api.replyError(403, "Invalid API Key")` and `api.fail()`
make the failures.

## Versions

- Jakarta Mail 2.1 (`jakarta.mail`). Tested with the Jakarta Mail API 2.1.5 and Angus Mail
  2.0.5, as a named module and on the class path.
- Java 11 or newer. Tested on Java 11, 17, 21 and 25.
- Spring's `JavaMailSenderImpl`: tested with Spring Framework 6.2 (Java 17 or newer).
- The old `javax.mail` name (JavaMail 1.x, Jakarta Mail 1.6) is not covered.

## License

MIT.
