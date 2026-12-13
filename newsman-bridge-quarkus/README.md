# NewsMAN for Quarkus

Use [NewsMAN](https://www.newsman.com) from a Quarkus application: the API client from your
settings, a mailer that sends Quarkus `Mail` objects through NewsMAN, a route for NewsMAN's
webhooks that fires CDI events, the services of the SDK as beans, the remarketing tracking
script and a readiness health check.

A Quarkus extension built on the
[NewsMAN SDK for Java](https://github.com/Newsman/newsman-sdk-java). Part of
[newsman-bridges-java](https://github.com/Newsman/newsman-bridges-java).

- Quarkus 3.40 and Quarkus 4.0 (one artifact for both)
- Java 17 or newer (Quarkus 4 itself needs Java 21)
- JVM mode. A native image is not tested: the extension registers the resource the SDK reads,
  and nothing more is known about it.

## Install

Maven:

```xml
<dependency>
  <groupId>app.newsman</groupId>
  <artifactId>newsman-bridge-quarkus</artifactId>
  <version>1.0.0</version>
</dependency>
```

Gradle:

```groovy
implementation 'app.newsman:newsman-bridge-quarkus:1.0.0'
```

Until version 1.0.0 is on Maven Central, build it from the source: see
[Until the artifacts are on Maven Central](../README.md#until-the-artifacts-are-on-maven-central).

The extension brings the NewsMAN SDK and the CDI container of Quarkus (`quarkus-arc`), in the
version of your application's Quarkus BOM. Each feature needs what your application most likely
already has:

| Feature | Needs |
|---|---|
| The client, the services, the tracking script | nothing more |
| `NewsmanMailer` | `quarkus-mailer` |
| Webhook route | the HTTP server of Quarkus: `quarkus-vertx-http`, which every REST extension brings |
| Health check | `quarkus-smallrye-health` |

Then set the API key:

```properties
quarkus.newsman.api-key=1-0123456789abcdef
quarkus.newsman.list-id=12345
```

The key is the API key of your NewsMAN account (Settings > API), written with the user id in
front: `<user id>-<api key>`. Keep it out of the source code, for example in the environment
variable `QUARKUS_NEWSMAN_API_KEY`.

Without a key the application starts as before. The client fails at its first use, with a
`NewsmanNotConfiguredException` that names the setting.

## Settings

| Setting | What it is | Default |
|---|---|---|
| `quarkus.newsman.api-key` | The API key, `<user id>-<api key>`; the key alone when `user-id` is set | |
| `quarkus.newsman.user-id` | The user id, when it is not part of `api-key` | |
| `quarkus.newsman.list-id` | The list the mailer sends from | |
| `quarkus.newsman.endpoint` | The address of the NewsMAN API | `https://api.newsman.app/v2/` |
| `quarkus.newsman.timeout` | How long one API call may take | `30S` |
| `quarkus.newsman.max-retries` | How many times a failed call that is safe to repeat is tried again | `2` |
| `quarkus.newsman.retry-delay` | The wait before the first retry; it doubles for each next one | `500ms` |
| `quarkus.newsman.wait-on-rate-limit` | A call that hit the rate limit of the account waits 61 seconds and is tried once more | `false` |
| `quarkus.newsman.user-agent-suffix` | Text added to the User-Agent header | `newsman-bridge-quarkus/1.0.0` |
| `quarkus.newsman.mail.smtp-account-id` | The SMTP account of the list, when the list has several | |
| `quarkus.newsman.webhook.enabled` (build time) | The application answers NewsMAN's webhook calls | `false` |
| `quarkus.newsman.webhook.path` (build time) | The path of the webhook route, under `quarkus.http.root-path` | `/newsman/webhook` |
| `quarkus.newsman.webhook.secret` | A long random text the webhook URL carries | |
| `quarkus.newsman.webhook.max-bytes` | The largest webhook body read, in bytes | `5000000` |
| `quarkus.newsman.tracking.remarketing-id` | The remarketing id of the list (Settings > Remarketing) | |
| `quarkus.newsman.tracking.site-id`, `.list-id`, `.form-id`, `.control-list-hash` | The four parts of the remarketing id, set one by one (`list-id` defaults to `quarkus.newsman.list-id`) | |
| `quarkus.newsman.tracking.script-host` | Another https address to load the tracking script from | |
| `quarkus.newsman.tracking.currency` | The currency of the prices on the pages, for example `EUR` | |
| `quarkus.newsman.health.enabled` (build time) | The readiness check `newsman` | `true` |
| `quarkus.newsman.health.cache` | How long the health check keeps an answer of NewsMAN | `60S` |

The settings marked "build time" are read when the application is built: a change needs a new
build. The others are read when the application starts. The API key and the webhook secret are
never written to a log, an exception message or `toString()`.

## The client

```java
@ApplicationScoped
public class Newsletter {
  @Inject NewsmanClient newsman;

  public List<Object> lists() {
    return newsman.list().all().asList();
  }
}
```

One client for the application, safe for use by many threads at once. Its calls block: make
them on a worker thread (`@Blocking`), not on an event loop thread. To change what the settings
do not cover, add a customizer bean:

```java
@Singleton
public class NewsmanLogging implements NewsmanClientCustomizer {
  @Override
  public void customize(NewsmanClient.Builder builder) {
    builder.logger(System.getLogger("newsman"));
  }
}
```

A `NewsmanClient` bean of your own takes the place of the extension's. A bean of the SDK's
`Transport` makes the HTTP calls in place of the JDK's HTTP client.

## Email through NewsMAN

`NewsmanMailer` sends Quarkus `Mail` objects through the NewsMAN transactional API, not through
an SMTP server. It needs `quarkus.newsman.api-key` and `quarkus.newsman.list-id`.

```java
@Inject NewsmanMailer mailer;

@Blocking
public void confirm(Order order, byte[] invoice) {
  List<SendResult> results = mailer.send(
      Mail.withHtml("john@example.org", "Your order", "<p>Thank you.</p>")
          .setFrom("shop@example.org")
          .addAttachment("invoice.pdf", invoice, "application/pdf"));
  String sendId = results.get(0).sendId();   // "queued" means NewsMAN took the message
}
```

- `send` waits for the answer of NewsMAN: call it from a worker thread. `sendAsync(mail)` gives
  a `Uni` that does the same work on the worker pool.
- The Quarkus `Mailer` bean is not replaced: it keeps sending through SMTP. Inject
  `NewsmanMailer` where the mail goes through NewsMAN.
- To, Cc, Bcc, Reply-To, subject, text, HTML, headers, attachments and inline attachments are
  sent. An address may carry a name: `John <john@example.org>`.
- The sender is `Mail.setFrom`, or the setting `quarkus.mailer.from`.
- With one To address the Cc addresses are a real Cc. With several, each To and Cc address gets
  a copy of its own, so that nobody gets the mail twice.
- Of several Reply-To addresses the first is used. The bounce address is not sent: NewsMAN
  handles the bounces itself.
- An inline attachment needs a content id; the HTML refers to it as `cid:` and the id.
- A mail without a sender, a recipient, a subject or a body is refused with the SDK's
  `InvalidArgumentException` before any call. A call that fails is one of the SDK's exceptions
  (`ApiException`, `TransportException`). A send is not tried again by itself: NewsMAN may
  have taken the message. A recipient NewsMAN refused has the status `rejected` in its result.
- `mailer.toEmail(mail)` gives the SDK's `Email`, for a send you want to change first.

`TransactionalMailer` of the SDK is a bean as well, for stored templates and the status of a
send.

## Webhooks

NewsMAN can call your application when something happens on a list: a subscribe, an
unsubscribe, a bounce, a spam complaint, a click.

```properties
quarkus.newsman.webhook.enabled=true
quarkus.newsman.webhook.secret=<a long random text>
```

Register the URL in NewsMAN with the secret as a query parameter:
`https://shop.example.org/newsman/webhook?secret=<the secret>`. Each event of a call is fired
as a CDI event of the SDK's type `WebhookEvent`:

```java
@ApplicationScoped
public class NewsmanEvents {
  void onNewsman(@Observes WebhookEvent event) {
    if (event.shouldStopSending()) {
      customers.stopNewsletter(event.email());
    }
  }
}
```

- NewsMAN does not sign its calls: the secret in the URL is what proves where a call comes
  from, so make it long and random. A wrong or missing secret is answered 403. Without
  `quarkus.newsman.webhook.secret` the route answers 404 to every call.
- The observers run on a worker thread, inside the call, one event after another, with a
  request context. An observer that throws makes the route answer 500, and NewsMAN sends the
  call again; the events after the failed one are not fired. An `@ObservesAsync` observer is
  not called.
- The other answers: 200 when every event was handled, 413 for a body larger than
  `quarkus.newsman.webhook.max-bytes`, 400 for a body that holds no list of events, 405 for
  anything but a POST.
- With `quarkus.http.auth.permission.*` rules, let the path through without a login.

## Services

These are beans; a bean of the same type in your application takes their place.

| Bean | What it does | Needs |
|---|---|---|
| `TransactionalMailer` | Transactional email (SDK) | `quarkus.newsman.list-id` |
| `SubscriberImporter` | Import many subscribers in few calls (SDK) | |
| `OrderSync` | Send orders to NewsMAN Remarketing (SDK) | |
| `NewsmanTracking` | The tracking script of a page | `quarkus.newsman.tracking.remarketing-id` |

```java
@Inject SubscriberImporter importer;
@Inject OrderSync orderSync;

List<String> importIds = importer.importSubscribers(12345,
    List.of(Map.of("email", "ana@example.org", "firstname", "Ana")));

orderSync.saveOrder(12345, order);
```

Quarkus decides which beans exist when it builds the application, so these beans are always
there. One whose setting is missing fails with a `NewsmanNotConfiguredException` when it is
first injected into a bean that is being made. Inject `Instance<NewsmanClient>` to decide at
run time.

## Tracking script

Set `quarkus.newsman.tracking.remarketing-id`. `NewsmanTracking` makes the script of a page;
print it before `</body>`:

```java
@Inject NewsmanTracking tracking;

String html = tracking.render();          // a page view; empty when no remarketing id is set
String withNonce = tracking.render(nonce); // with the nonce of your Content Security Policy
```

A page that reports more adds it to a script of its own:

```java
String html = tracking.script(nonce)
    .viewProduct(Map.of("id", product.sku(), "name", product.name(), "price", product.price()))
    .render();
```

Every value is encoded for use inside a script element: print the text without escaping (in a
Qute template: `{html.raw}`). Each call of `script()` gives a new script: a script belongs to
one page view.

## Health

With `quarkus-smallrye-health`, the readiness endpoint (`/q/health/ready`) has a check named
`newsman`. It asks NewsMAN for the lists of the account, once, without retries, and keeps the
answer for `quarkus.newsman.health.cache`, so health probes do not use up the rate limit of
the account.

- `UP`: NewsMAN answered. Data: `userId`, `endpoint`, `lists` (how many).
- `UP` with `rateLimited: true`: the account hit its rate limit.
- `UP` with `configured: false`: no API key is set, the application does not use NewsMAN.
- `DOWN`: no answer, or NewsMAN refused the call (a wrong key). Data: `error`, `code`.

The data never holds the API key. `quarkus.newsman.health.enabled=false` leaves the check out
of the application.

## Testing your application

Put the SDK's fake API in place of NewsMAN with a bean in `src/test/java`: the client of the
extension talks to it, and nothing leaves the machine.

```java
@Singleton
public class NewsmanMock {
  @Produces
  @Singleton
  MockApi mockApi() {
    return new MockApi();
  }
}
```

```java
@QuarkusTest
class SignupTest {
  @Inject MockApi newsman;
  @Inject SignupService signups;

  @BeforeEach
  void emptyTheMock() {
    newsman.reset();
  }

  @Test
  void signingUpSubscribesToTheNewsletter() {
    newsman.reply("4321");

    signups.signUp("ana@example.org", "203.0.113.7");

    assertEquals("subscriber.saveSubscribe", newsman.lastRequest().operation());
    assertEquals("ana@example.org", newsman.lastRequest().param("email"));
  }
}
```

- The mock answers what the test queued (`reply`, `replyError`, `fail`) and records every
  call; a call nobody queued an answer for fails the test.
- With the mock in place the client needs no `quarkus.newsman.api-key` and does not wait
  between two tries.
- The application is started once for the tests: `reset()` empties the mock before each test.
