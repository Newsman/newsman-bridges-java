# NewsMAN bridges for Java

Small libraries that connect the [NewsMAN SDK for Java](https://github.com/Newsman/newsman-sdk-java)
(`app.newsman:newsman-sdk`) to the frameworks of the Java world. One repository, one Maven
module per bridge.

| Artifact | For |
| --- | --- |
| [`newsman-bridge-spring-boot`](newsman-bridge-spring-boot) | Spring Boot 3.5 and 4: settings, client bean, `JavaMailSender` through NewsMAN, webhook endpoint with application events, services, tracking script, health indicator, rate limiter shared through Redis, test helper |
| [`newsman-bridge-jakarta-mail`](newsman-bridge-jakarta-mail) | Jakarta Mail 2.1: a transport (protocol `newsman`), so code that sends with Jakarta Mail goes through NewsMAN by settings only |
| [`newsman-bridge-quarkus`](newsman-bridge-quarkus) | Quarkus 3.40 and 4: settings, client and service beans, mailer for Quarkus `Mail` objects, webhook route with CDI events, tracking script, readiness check |
| [`newsman-bridge-micronaut`](newsman-bridge-micronaut) | Micronaut 4.10 and 5: settings, client and service beans, sender for Micronaut Email, webhook controller with application events, tracking script, health indicator |

Every artifact has the group id `app.newsman`. The README of each module has the dependency
lines, the settings and the supported versions. The Jakarta Mail
bridge runs on Java 11 or newer; the others need Java 17 or newer, as their frameworks do.

## Until the artifacts are on Maven Central

Build the SDK and the bridges from the source, with Java 17 or newer. This puts the jars into
your local Maven repository (`~/.m2`), where Maven finds them, and Gradle too with
`mavenLocal()` in its `repositories`:

```sh
git clone https://github.com/Newsman/newsman-sdk-java
(cd newsman-sdk-java && git checkout 1.0.0 && ./mvnw install -DskipTests)

git clone https://github.com/Newsman/newsman-bridges-java
(cd newsman-bridges-java && git checkout 1.0.0 && ./mvnw install -DskipTests)
```

## Without a bridge

An application on a framework that is not listed needs no bridge: the SDK alone has the client,
the mailer, the webhook reader and the tracking script.

## Working here

```sh
# The bridges take the SDK from the local Maven repository, so a change to both can be tried
# together.
git clone https://github.com/Newsman/newsman-sdk-java ../newsman-sdk-java
(cd ../newsman-sdk-java && ./mvnw -q install -DskipTests)

./mvnw -Pstrict verify                                            # every bridge
./mvnw -q -N install                                              # the parent alone, then
./mvnw -f newsman-bridge-spring-boot/pom.xml -Pstrict verify      # one bridge
```

`-Pstrict` makes compiler and Javadoc warnings errors. Other framework versions are a property
of each module: `-Dspring-boot.version=4.2.0`, `-Dquarkus.version=4.0.2`,
`-Dmicronaut.platform.version=5.2.10`. Run `clean` when you change one.
The tests need no network and no NewsMAN account: they use the mock of the SDK
(`app.newsman.sdk.testing.MockApi`).

## License

MIT, see [LICENSE](LICENSE).
