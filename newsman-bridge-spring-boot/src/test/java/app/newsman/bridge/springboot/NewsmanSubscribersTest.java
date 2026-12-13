package app.newsman.bridge.springboot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.newsman.sdk.ApiException;
import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.testing.MockApi;
import app.newsman.sdk.testing.RecordedRequest;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class NewsmanSubscribersTest {
  private MockApi api;
  private NewsmanSubscribers subscribers;

  @BeforeEach
  void setUp() {
    api = new MockApi();
    subscribers = new NewsmanSubscribers(api.client(), 12345);
  }

  @Test
  void subscribeSavesTheAddressOnTheList() {
    api.reply("4321");

    assertThat(subscribers.subscribe("ana@example.org", "203.0.113.7").asString())
        .isEqualTo("4321");

    RecordedRequest request = api.lastRequest();
    assertThat(request.operation()).isEqualTo("subscriber.saveSubscribe");
    assertThat(request.param("list_id")).hasToString("12345");
    assertThat(request.param("email")).isEqualTo("ana@example.org");
    assertThat(request.param("ip")).isEqualTo("203.0.113.7");
    // The SDK sends what was left out as null: nothing of the subscriber is changed.
    assertThat(request.param("firstname")).isNull();
    assertThat(request.param("props")).isNull();
  }

  @Test
  void subscribeTakesTheNameAndOtherFields() {
    api.reply("4321");

    subscribers.subscribe("ana@example.org", "203.0.113.7", "Ana", "Pop", Map.of("city", "Cluj"));

    RecordedRequest request = api.lastRequest();
    assertThat(request.param("firstname")).isEqualTo("Ana");
    assertThat(request.param("lastname")).isEqualTo("Pop");
    assertThat(request.param("props")).isEqualTo(Map.of("city", "Cluj"));
  }

  @Test
  void subscribeWithConfirmationAsksNewsmanToSendTheConfirmationEmail() {
    api.reply("77");

    subscribers.subscribeWithConfirmation("ana@example.org", "203.0.113.7", "Ana", null, null);

    RecordedRequest request = api.lastRequest();
    assertThat(request.operation()).isEqualTo("subscriber.initSubscribe");
    assertThat(request.param("email")).isEqualTo("ana@example.org");
    assertThat(request.param("firstname")).isEqualTo("Ana");
  }

  @Test
  void unsubscribeTakesTheAddressOffTheList() {
    api.reply("4321");

    subscribers.unsubscribe("ana@example.org", "203.0.113.7");

    RecordedRequest request = api.lastRequest();
    assertThat(request.operation()).isEqualTo("subscriber.saveUnsubscribe");
    assertThat(request.param("list_id")).hasToString("12345");
    assertThat(request.param("email")).isEqualTo("ana@example.org");
    assertThat(request.param("ip")).isEqualTo("203.0.113.7");
  }

  @Test
  void findGivesTheSubscriberOrNothing() {
    api.reply(Map.of("subscriber_id", "4321", "email", "ana@example.org", "status", "subscribed"))
        .replyError(121, "Could not load subscriber");

    assertThat(subscribers.find("ana@example.org"))
        .hasValueSatisfying(found -> assertThat(found.get("status")).isEqualTo("subscribed"));
    assertThat(api.lastRequest().operation()).isEqualTo("subscriber.getByEmail");
    assertThat(api.lastRequest().param("email")).isEqualTo("ana@example.org");
    assertThat(subscribers.find("nobody@example.org")).isEmpty();
  }

  @Test
  void findLetsOtherFailuresThrough() {
    api.replyError(101, "Not allowed for list_id = 12345");

    assertThatThrownBy(() -> subscribers.find("ana@example.org"))
        .isInstanceOf(ApiException.class)
        .hasMessageContaining("Not allowed");
  }

  @Test
  void itNeedsAClientAndNeverShowsTheKey() {
    assertThatThrownBy(() -> new NewsmanSubscribers(null, 1))
        .isInstanceOf(InvalidArgumentException.class);
    assertThat(subscribers.toString()).contains("12345").doesNotContain("testkey");
    assertThat(subscribers.listId()).isEqualTo(12345);
  }
}
