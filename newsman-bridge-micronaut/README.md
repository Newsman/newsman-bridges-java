# NewsMAN for Micronaut

Use [NewsMAN](https://www.newsman.com) from a Micronaut application: the API client from your
settings, a sender for Micronaut Email that sends through NewsMAN, an endpoint for NewsMAN's
webhooks that publishes application events, the services of the SDK as beans, the remarketing
tracking script and a health indicator.

Built on the [NewsMAN SDK for Java](https://github.com/Newsman/newsman-sdk-java). Part of
[newsman-bridges-java](https://github.com/Newsman/newsman-bridges-java).

- Java 17 or newer
- Micronaut 4.10 and Micronaut 5 (one artifact for both; Micronaut 5 itself needs Java 25)

## Install

Maven:

```xml
<dependency>
  <groupId>app.newsman</groupId>
  <artifactId>newsman-bridge-micronaut</artifactId>
  <version>1.0.0</version>
</dependency>
```

Gradle:

```groovy
implementation 'app.newsman:newsman-bridge-micronaut:1.0.0'
```

Until version 1.0.0 is on Maven Central, build it from the source: see
[Until the artifacts are on Maven Central](../README.md#until-the-artifacts-are-on-maven-central).

The bridge brings the NewsMAN SDK and nothing of Micronaut: it uses the Micronaut of your
application. Its beans are ready in the jar, so it needs no annotation processor of its own.
Each feature needs what your application most likely already has:

| Feature | Needs |
|---|---|
| The client, the services, the tracking script | nothing more |
| Email | `io.micronaut.email:micronaut-email` |
| Webhook | an HTTP server (`io.micronaut:micronaut-http-server-netty`) |
| Health | `io.micronaut:micronaut-management` |

A feature whose module is missing stays off; the rest works.

Then set the API key and the list:

```properties
# application.properties
newsman.api-key=<user id>-<api key>
newsman.list-id=12345
```

The key is the API key of your NewsMAN account (Settings > API), written as
`<user id>-<api key>`. Keep it out of the code: Micronaut also reads it from the environment
variable `NEWSMAN_API_KEY`.

## Settings

| Setting | What it is | Default |
|---|---|---|
| `newsman.api-key` | The API key, `<user id>-<api key>`. Without it the bridge makes no client | |
| `newsman.user-id` | The user id, when `newsman.api-key` holds the key alone | |
| `newsman.list-id` | The list the email sender uses | |
| `newsman.endpoint` | The address of the NewsMAN API | `https://api.newsman.app/v2/` |
| `newsman.timeout` | How long one API call may take | `30s` |
| `newsman.max-retries` | How many times a failed call that is safe to repeat is tried again | `2` |
| `newsman.retry-delay` | The wait before the first retry; it doubles for each next one | `500ms` |
| `newsman.wait-on-rate-limit` | Wait 61 seconds and try once more when the account hit its rate limit | `false` |
| `newsman.user-agent-suffix` | Text added to the User-Agent header of the API calls | `newsman-bridge-micronaut/1.0.0` |
| `newsman.mail.enabled` | Micronaut Email sends through NewsMAN | `false` |
| `newsman.mail.smtp-account-id` | The SMTP account of the list, when the list has several | |
| `newsman.webhook.enabled` | Answer the calls of NewsMAN's webhooks | `false` |
| `newsman.webhook.path` | The path of the webhook endpoint | `/newsman/webhook` |
| `newsman.webhook.secret` | A long random text the webhook URL carries | |
| `newsman.webhook.max-bytes` | The largest webhook body taken, in bytes | `5000000` |
| `newsman.tracking.remarketing-id` | The remarketing id of the list, `site-list-form-hash` | |
| `newsman.tracking.site-id`, `.list-id`, `.form-id`, `.control-list-hash` | The four parts of the remarketing id, set one by one (`list-id` defaults to `newsman.list-id`) | |
| `newsman.tracking.script-host` | Another https address to load the tracking script from | |
| `newsman.tracking.currency` | The currency of the prices on the pages, for example `EUR` | |
| `newsman.health.enabled` | Report NewsMAN in the health endpoint | `true` |
| `newsman.health.cache` | How long the health indicator keeps an answer of NewsMAN | `60s` |

The settings are the bean `NewsmanConfiguration`. Your IDE knows them: the jar carries their
descriptions. The API key and the webhook secret are never part of a `toString()`, an exception
message or a log line of the bridge.

## The client

```java
import app.newsman.sdk.NewsmanClient;
import jakarta.inject.Singleton;

@Singleton
class Newsletter {
  private final NewsmanClient newsman;

  Newsletter(NewsmanClient newsman) {
    this.newsman = newsman;
  }

  List<Object> lists() {
    return newsman.list().all().asList();
  }
}
```

`NewsmanClient` is one client for the application, safe for use by many threads at once. It is
there when `newsman.api-key` is set.

To change the client before it is built, declare a `NewsmanClientCustomizer`; several are
applied in their `@Order`:

```java
@Singleton
class NewsmanLogging implements NewsmanClientCustomizer {
  @Override
  public void customize(NewsmanClient.Builder builder) {
    builder.logger(System.getLogger("newsman"));
  }
}
```

- A bean of the SDK's `Transport`, when your application has one, makes the HTTP calls in
  place of the JDK's HTTP client, and a bean of the SDK's `RateLimiter` paces them.
- A `NewsmanClient` bean of your own takes the place of the bridge's: declare it and the bridge
  makes none (`@Replaces(NewsmanClient.class)` works too). The same holds for the other beans
  below.

## Email through NewsMAN

With `io.micronaut.email:micronaut-email` in the application:

```properties
newsman.mail.enabled=true
```

The bridge then adds the sender named `newsman` to Micronaut Email. It needs `newsman.api-key`
and `newsman.list-id`.

```java
import io.micronaut.email.Email;
import io.micronaut.email.EmailSender;
import jakarta.inject.Singleton;

@Singleton
class OrderMail {
  private final EmailSender<?, ?> emailSender;

  OrderMail(EmailSender<?, ?> emailSender) {
    this.emailSender = emailSender;
  }

  void confirm(String address) {
    emailSender.send(Email.builder()
        .from("shop@example.org")
        .to(address)
        .subject("Your order")
        .body("<p>Thank you.</p>", "Thank you."));
  }
}
```

- The sender, the recipients, Cc, Bcc, Reply-To, the subject, the text and the HTML body and
  the attachments are sent. An attachment with the disposition `inline` and a content id
  becomes an image the HTML body shows with `<img src="cid:...">`.
- NewsMAN sends each recipient a copy of their own. With one recipient the people in Cc are a
  real Cc; with several recipients they are recipients too, so that nobody gets the message
  twice. Bcc addresses get a hidden copy. NewsMAN takes one Reply-To address: the last one.
- When the application has several senders, ask for this one with `@Named("newsman")`.
- A failed send is an `EmailException`; its cause is the exception of the SDK.

The answer is one result per recipient:

```java
import app.newsman.sdk.message.SendResult;

EmailSender<app.newsman.sdk.message.Email.Builder, List<SendResult>> emailSender;

List<SendResult> results = emailSender.send(email);
results.get(0).status(); // "queued": NewsMAN took the message; "rejected": it did not
results.get(0).reason(); // why a rejected message was not taken
results.get(0).sendId(); // the id the history and the webhook events carry
```

"Queued" means NewsMAN took the message, not that it was delivered. A rejected recipient is in
the results; no exception is thrown for it. To learn what became of a message:

```java
transactionalMailer.statusOf(results.get(0)).state(); // sent, viewed, bounced, ...
```

What NewsMAN has and Micronaut Email has no word for (a stored template, values for
placeholders, extra headers) is added to the request:

```java
emailSender.send(email, request -> request.header("X-Order", "1042").param("name", "Ana"));
```

## Webhooks

NewsMAN can call your application when something happens on a list: a subscribe, an
unsubscribe, a bounce, a spam complaint, a click.

```properties
newsman.webhook.enabled=true
newsman.webhook.secret=<a long random text>
```

Register the URL in NewsMAN with the secret as a query parameter:
`https://shop.example.org/newsman/webhook?secret=<the secret>`.

Each event of a call is published as a `NewsmanWebhookEvent`, in their order:

```java
import app.newsman.bridge.micronaut.NewsmanWebhookEvent;
import app.newsman.sdk.webhook.WebhookEvent;
import io.micronaut.runtime.event.annotation.EventListener;
import jakarta.inject.Singleton;

@Singleton
class NewsletterListener {
  @EventListener
  void onNewsman(NewsmanWebhookEvent webhook) {
    WebhookEvent event = webhook.event();
    if (event.shouldStopSending()) {
      customers.stopNewsletter(event.email());
    }
  }
}
```

- NewsMAN does not sign its calls: the secret in the URL is what proves where a call comes
  from, so make it long and random. A wrong or missing secret is answered 403. Without a secret
  in the settings the endpoint is not there (404).
- The endpoint answers 200 when every event was handled, 413 when the body is larger than
  `newsman.webhook.max-bytes` and 400 when the body does not hold a list of events.
- A listener that throws makes the endpoint answer 500, and NewsMAN sends the call again: a
  listener must cope with an event it has already seen. The events after it are not published.
- The listeners run on Micronaut's blocking executor, so they may wait for a database.
- Micronaut's own limit `micronaut.server.max-request-size` applies before the bridge's.
- With Micronaut Security, let the path in without a login, for example
  `micronaut.security.intercept-url-map[0].pattern=/newsman/webhook` with
  `micronaut.security.intercept-url-map[0].access=isAnonymous()`.

## Services

The services of the SDK are beans, made with the client:

```java
import app.newsman.sdk.commerce.OrderSync;
import app.newsman.sdk.data.SubscriberImporter;
import app.newsman.sdk.message.TransactionalMailer;

@Singleton
class Sync {
  Sync(SubscriberImporter importer, OrderSync orders, TransactionalMailer mailer) {
    // ...
  }
}
```

| Bean | What it does | There when |
|---|---|---|
| `SubscriberImporter` | Imports many subscribers, cut into calls NewsMAN takes | `newsman.api-key` is set |
| `OrderSync` | Saves the orders of a shop into NewsMAN | `newsman.api-key` is set |
| `TransactionalMailer` | Sends transactional emails and asks what became of them | `newsman.api-key` and `newsman.list-id` are set |

## Tracking script

Set `newsman.tracking.remarketing-id` (NewsMAN account, Settings > Remarketing). The bean
`NewsmanTracking` makes the script of a page; print it, without escaping, before `</body>`:

```java
@Controller("/")
class HomeController {
  private final NewsmanTracking tracking;

  HomeController(NewsmanTracking tracking) {
    this.tracking = tracking;
  }

  @View("home")
  @Get
  Map<String, Object> home() {
    return Map.of("newsmanScript", tracking.render());
  }
}
```

```html
<!-- Thymeleaf -->
<th:block th:utext="${newsmanScript}"></th:block>
```

- `tracking.render(nonce)` adds the nonce of your Content Security Policy to the script.
- A page that reports more than the page view adds it to a script of its own:
  `tracking.script(nonce).viewProduct(Map.of("id", "S-003", "name", "Jacket", "price", "249")).render()`.
- Without a remarketing id `render()` gives an empty text, so the same template works where
  tracking is off.

## Health

With `io.micronaut:micronaut-management` in the application, the health endpoint (`/health`)
also reports NewsMAN, under the name `newsman`:

```json
{"name": "newsman", "status": "UP",
 "details": {"userId": "1", "endpoint": "https://api.newsman.app/v2/", "lists": 2}}
```

- It asks NewsMAN for the lists of the account, a cheap read: UP when the API answers and takes
  the key, DOWN when the call fails, UNKNOWN when the account hit its rate limit.
- The answer is kept for `newsman.health.cache` (60 seconds), so that health probes do not use
  up the rate limit of the account.
- The details never hold the API key.
- `newsman.health.enabled=false` leaves NewsMAN out.

## Testing your application

The SDK has a fake API, `MockApi`. It is a `Transport`: declare it as a bean in your tests and
the client of the bridge talks to it, so nothing leaves the machine.

```java
import app.newsman.sdk.testing.MockApi;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Property;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

@MicronautTest
@Property(name = "newsman.api-key", value = "1-testkey")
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

  @Factory
  static class NewsmanMock {
    @Singleton
    MockApi mockApi() {
      return new MockApi();
    }
  }
}
```

- The mock answers what the test queued (`reply`, `replyError`, `fail`) and records every
  call; a call nobody queued an answer for fails the test.
- The tests still need a `newsman.api-key`; any text of the shape `<number>-<text>` will do.
- With the mock as the transport the client does not wait between two tries.
- Email sent through Micronaut Email arrives at the mock as `transactional.messageSend`.
- To test a webhook listener, publish the event yourself:
  `publisher.publishEvent(new NewsmanWebhookEvent(WebhookEvent.of("unsub", Map.of("email", "ana@example.org"))))`
  with an `ApplicationEventPublisher<NewsmanWebhookEvent>`.

## License

MIT
