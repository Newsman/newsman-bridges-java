# NewsMAN for Spring Boot

Use [NewsMAN](https://www.newsman.com) from a Spring Boot application: the API client from your
settings, a `JavaMailSender` that sends through NewsMAN, an endpoint for NewsMAN's webhooks that
publishes Spring application events, the services of the SDK as beans, the remarketing tracking
script, a health indicator, a rate limiter shared through Redis and a test helper.

A Spring Boot starter built on the
[NewsMAN SDK for Java](https://github.com/Newsman/newsman-sdk-java). Part of
[newsman-bridges-java](https://github.com/Newsman/newsman-bridges-java).

- Java 17 or newer
- Spring Boot 3.5 and Spring Boot 4 (one artifact for both)

## Install

Maven:

```xml
<dependency>
  <groupId>app.newsman</groupId>
  <artifactId>newsman-bridge-spring-boot</artifactId>
  <version>1.0.0</version>
</dependency>
```

Gradle:

```groovy
implementation 'app.newsman:newsman-bridge-spring-boot:1.0.0'
```

Until version 1.0.0 is on Maven Central, build it from the source: see
[Until the artifacts are on Maven Central](../README.md#until-the-artifacts-are-on-maven-central).

The bridge brings the NewsMAN SDK and nothing of Spring: it uses the Spring Boot of your
application. Each feature needs what your application most likely already has:

| Feature | Needs |
|---|---|
| The client, the services, the tracking script | nothing more |
| Mail | `spring-boot-starter-mail` |
| Webhook | Spring MVC (`spring-boot-starter-web`, or `spring-boot-starter-webmvc` on Spring Boot 4) |
| Health indicator | `spring-boot-starter-actuator` |
| Shared rate limiter | `spring-boot-starter-data-redis` |

Then set the API key:

```properties
newsman.api-key=1-0123456789abcdef
newsman.list-id=12345
```

The key is the API key of your NewsMAN account (Settings > API), written with the user id in
front: `<user id>-<api key>`. Keep it out of the source code, for example in the environment
variable `NEWSMAN_API_KEY`, which Spring Boot reads as `newsman.api-key`.

Without a key the bridge makes no client and no service, and nothing fails: an application
that does not use NewsMAN in some environment starts as before.

## Settings

| Setting | What it is | Default |
|---|---|---|
| `newsman.api-key` | The API key, `<user id>-<api key>`; the key alone when `newsman.user-id` is set | |
| `newsman.user-id` | The user id, when it is not part of `newsman.api-key` | |
| `newsman.list-id` | The list the mail sender and the subscriber helper use | |
| `newsman.endpoint` | The address of the NewsMAN API | `https://api.newsman.app/v2/` |
| `newsman.timeout` | How long one API call may take | `30s` |
| `newsman.max-retries` | How many times a failed call that is safe to repeat is tried again | `2` |
| `newsman.retry-delay` | The wait before the first retry; it doubles for each next one | `500ms` |
| `newsman.wait-on-rate-limit` | A call that hit the rate limit of the account waits 61 seconds and is tried once more | `false` |
| `newsman.user-agent-suffix` | Text added to the User-Agent header | `newsman-bridge-spring-boot/1.0.0` |
| `newsman.mail.enabled` | The `JavaMailSender` of the application sends through NewsMAN | `false` |
| `newsman.mail.smtp-account-id` | The SMTP account of the list, when the list has several | |
| `newsman.webhook.enabled` | The application answers NewsMAN's webhook calls | `false` |
| `newsman.webhook.path` | The path of the webhook endpoint | `/newsman/webhook` |
| `newsman.webhook.secret` | A long random text the webhook URL carries | |
| `newsman.webhook.max-bytes` | The largest webhook body read, in bytes | `5000000` |
| `newsman.tracking.remarketing-id` | The remarketing id of the list (Settings > Remarketing) | |
| `newsman.tracking.site-id`, `.list-id`, `.form-id`, `.control-list-hash` | The four parts of the remarketing id, set one by one (`list-id` defaults to `newsman.list-id`) | |
| `newsman.tracking.script-host` | Another https address to load the tracking script from | |
| `newsman.tracking.currency` | The currency of the prices on the pages, for example `EUR` | |
| `newsman.rate-limiter.redis.enabled` | The API calls of every instance are paced together through Redis | `false` |
| `newsman.rate-limiter.redis.share` | The part of every NewsMAN limit this application may use, above 0 and up to 1 | `1` |
| `newsman.rate-limiter.redis.max-wait` | The longest wait before one call | `2m` |
| `newsman.rate-limiter.redis.key-prefix` | Put before every Redis key | `newsman:rate:` |
| `newsman.health.cache` | How long the health indicator keeps an answer of NewsMAN | `60s` |
| `management.health.newsman.enabled` | The health indicator | `true` |

Your IDE completes and describes these settings. The API key and the webhook secret are never
written to a log, an exception message or `toString()`.

## The client

```java
@Service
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

One client for the application, safe for use by many threads at once. To change what the
settings do not cover, add a customizer:

```java
@Bean
NewsmanClientCustomizer newsmanLogging() {
  return builder -> builder.logger(System.getLogger("newsman"));
}
```

A `NewsmanClient` bean of your own takes the place of the bridge's. A bean of the SDK's
`Transport` makes the HTTP calls in place of the JDK's HTTP client, and a bean of the SDK's
`RateLimiter` paces them.

## Email through NewsMAN

```properties
newsman.mail.enabled=true
```

The `JavaMailSender` of the application then sends through the NewsMAN transactional API, not
through an SMTP server. It needs `newsman.api-key` and `newsman.list-id`. It is off by default,
so adding the bridge never changes where an application's email goes; turned on, Spring Boot's
own sender (`spring.mail.*`) is not made.

```java
MimeMessage message = mailSender.createMimeMessage();
MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
helper.setFrom("shop@example.org");
helper.setTo("john@example.org");
helper.setSubject("Your order");
helper.setText("Thank you.", "<p>Thank you.</p>");
helper.addAttachment("invoice.pdf", invoice);
mailSender.send(message);
```

- The message goes as the MIME text Spring built, so attachments, Cc, Reply-To and the other
  headers stay as they are. It is sent to its To, Cc and Bcc addresses; the Bcc header is not
  part of what is sent.
- A `SimpleMailMessage` works too; its text is sent as UTF-8.
- Give `MimeMessageHelper` the encoding (`"UTF-8"`) when the text is not plain ASCII.
- Failures are Spring's own exceptions: `MailAuthenticationException` when NewsMAN refuses the
  API key, `MailSendException` when NewsMAN did not take a message (the failed messages and
  the reasons are in `getFailedMessages()`; the other messages of the call were sent),
  `MailParseException` when a message cannot be read or written. A message NewsMAN rejected for
  one of its recipients counts as failed.
- A send is not tried again by itself: NewsMAN may have taken the message.

To keep the id of a send, or to look at each recipient:

```java
List<SendResult> results = newsmanMailSender.sendForResults(message);
String sendId = results.get(0).sendId();   // "queued" means NewsMAN took the message
```

`TransactionalMailer` of the SDK is a bean as well, for stored templates and the status of a
send.

## Webhooks

NewsMAN can call your application when something happens on a list: a subscribe, an
unsubscribe, a bounce, a spam complaint, a click.

```properties
newsman.webhook.enabled=true
newsman.webhook.secret=<a long random text>
```

Register the URL in NewsMAN with the secret as a query parameter:
`https://shop.example.org/newsman/webhook?secret=<the secret>`. Each event of a call is
published as a Spring application event:

```java
@Component
class NewsmanEvents {
  @EventListener
  void onNewsman(NewsmanWebhookEvent webhook) {
    WebhookEvent event = webhook.event();
    if (event.shouldStopSending()) {
      customers.stopNewsletter(event.email());
    }
  }

  @EventListener(condition = "#root.event.type() == 'unsub'")
  void onUnsubscribe(NewsmanWebhookEvent webhook) {
    // ...
  }
}
```

- NewsMAN does not sign its calls: the secret in the URL is what proves where a call comes
  from, so make it long and random. A wrong or missing secret is answered 403. Without
  `newsman.webhook.secret` the endpoint is not mounted.
- The listeners run inside the call, one event after another. A listener that throws makes
  the endpoint answer 500, and NewsMAN sends the call again; the events after the failed one
  are not published. An `@Async` listener does not report its failures this way.
- The other answers: 200 when every event was handled, 413 for a body larger than
  `newsman.webhook.max-bytes`, 400 for a body that holds no list of events, 405 for anything
  but a POST.
- With Spring Security, let the path through without a login and without a CSRF token.
- Spring MVC only. A WebFlux application is not covered: read the events there with the SDK's
  `Webhook` class.

## Services

These are beans when there is a client; a bean of the same type in your application takes
their place.

| Bean | What it does | Needs |
|---|---|---|
| `NewsmanSubscribers` | Subscribe, unsubscribe and look up an address on the list | `newsman.list-id` |
| `TransactionalMailer` | Transactional email (SDK) | `newsman.list-id` |
| `SubscriberImporter` | Import many subscribers in few calls (SDK) | |
| `OrderSync` | Send orders to NewsMAN Remarketing (SDK) | |
| `CsvDownload` | Fetch the CSV exports (SDK) | |

```java
subscribers.subscribe("ana@example.org", request.getRemoteAddr());
subscribers.subscribe("ana@example.org", request.getRemoteAddr(), "Ana", "Pop", Map.of("city", "Cluj"));
subscribers.subscribeWithConfirmation("ana@example.org", request.getRemoteAddr(), "Ana", null, null); // double opt-in
subscribers.unsubscribe("ana@example.org", request.getRemoteAddr());
Optional<Map<String, Object>> ana = subscribers.find("ana@example.org");

List<String> importIds = importer.importSubscribers(12345,
    List.of(Map.of("email", "ana@example.org", "firstname", "Ana")));

orderSync.saveOrder(12345, order);
```

## Tracking script

Set `newsman.tracking.remarketing-id`. The bean `newsmanTracking` makes the script of a page.
In a Thymeleaf layout, before `</body>`:

```html
<th:block th:utext="${@newsmanTracking.render()}"></th:block>
```

This reports a page view; it prints nothing when no remarketing id is set. With a Content
Security Policy that uses nonces, pass the nonce of the page:
`${@newsmanTracking.render(cspNonce)}`.

A page that reports more adds it to a script of its own:

```java
@GetMapping("/products/{sku}")
String product(@PathVariable String sku, Model model) {
  Product product = products.find(sku);
  model.addAttribute("newsmanScript", tracking.script(nonce)
      .viewProduct(Map.of("id", product.sku(), "name", product.name(), "price", product.price())));
  return "product";
}
```

```html
<th:block th:utext="${newsmanScript.render()}"></th:block>
```

Every value is encoded for use inside a script element, so `th:utext` is safe here. Each call
of `script()` gives a new script: a script belongs to one page view. The bridge does not depend
on Thymeleaf; any template engine can print the text.

## Health

With Spring Boot Actuator, the health endpoint has a `newsman` entry. It asks NewsMAN for the
lists of the account, once, without retries, and keeps the answer for `newsman.health.cache`,
so health probes do not use up the rate limit of the account.

- `UP`: NewsMAN answered. Details: `userId`, `endpoint`, `lists` (how many).
- `DOWN`: no answer, or NewsMAN refused the call (a wrong key). Details: `error`, `code`.
- `UNKNOWN`: the account hit its rate limit.

The details never hold the API key. `management.health.newsman.enabled=false` turns the entry
off.

## A rate limiter shared through Redis

NewsMAN limits the calls of an account. An application that runs on several machines can pace
the calls of all of them together:

```properties
newsman.rate-limiter.redis.enabled=true
```

The client then waits before a call that would pass a limit, and fails with the SDK's
`RateLimitException` when the wait would be longer than `newsman.rate-limiter.redis.max-wait`.
The count lives in the Redis of the application (Spring Data Redis, Redis 5 or newer), under
the keys `newsman:rate:*`. The keys and the script are those of the NewsMAN bridges for other
languages, so applications in several languages can share one count. Give each NewsMAN account
its own `key-prefix` when several accounts share one Redis.

## Testing your application

`NewsmanMockConfiguration` puts the SDK's fake API in place of NewsMAN: the client of the
bridge talks to it, and nothing leaves the machine.

```java
@SpringBootTest
@Import(NewsmanMockConfiguration.class)
class SignupTest {
  @Autowired MockApi newsman;
  @Autowired SignupService signups;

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
- With the mock in place the client needs no `newsman.api-key` and does not wait between two
  tries.
- Spring keeps the application context, and the mock with it, for the tests that share the
  context: assert on `lastRequest()`, or mark the class with
  `@DirtiesContext(classMode = ClassMode.BEFORE_EACH_TEST_METHOD)` to start each test with an
  empty mock.
- Email sent through the `JavaMailSender` arrives at the mock as `transactional.messageSendRaw`.

## License

MIT
