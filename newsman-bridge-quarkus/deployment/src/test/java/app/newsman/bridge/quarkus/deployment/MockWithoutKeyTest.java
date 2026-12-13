package app.newsman.bridge.quarkus.deployment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import app.newsman.bridge.quarkus.NewsmanMailer;
import app.newsman.bridge.quarkus.NewsmanNotConfiguredException;
import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.TransportException;
import app.newsman.sdk.testing.MockApi;
import io.quarkus.mailer.Mail;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.inject.Inject;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/** A test of an application: the mock in place of NewsMAN, no key, no list. */
class MockWithoutKeyTest {
  @RegisterExtension
  static final QuarkusExtensionTest APP = TestApp.with(MockTransport.class);

  @Inject MockApi api;
  @Inject NewsmanClient client;
  @Inject NewsmanMailer mailer;

  @BeforeEach
  void emptyTheMock() {
    api.reset();
  }

  @Test
  void withTheMockInPlaceTheClientNeedsNoKey() {
    api.reply(List.of());

    client.list().all();

    assertEquals("1", client.userId());
    assertEquals("list.all", api.lastRequest().operation());
    assertTrue(client.userAgent().contains("newsman-bridge-quarkus/1.0.0"), client.userAgent());
  }

  @Test
  void withTheMockInPlaceTheClientDoesNotWaitBetweenTwoTries() {
    api.fail().fail().fail();

    assertThrows(TransportException.class, () -> client.list().all());

    assertEquals(3, api.requests().size());
  }

  @Test
  void theMailerNamesTheMissingList() {
    Mail mail = Mail.withText("john@example.org", "Hello", "Hi").setFrom("shop@example.org");

    NewsmanNotConfiguredException e =
        assertThrows(NewsmanNotConfiguredException.class, () -> mailer.send(mail));

    assertTrue(e.getMessage().contains("quarkus.newsman.list-id"), e.getMessage());
    assertEquals(0, api.requests().size());
  }
}
