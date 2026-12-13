package app.newsman.bridge.springboot;

import app.newsman.sdk.ApiException;
import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.NewsmanClient;
import app.newsman.sdk.NewsmanException;
import app.newsman.sdk.Result;
import app.newsman.sdk.api.SubscriberGetByEmailParams;
import app.newsman.sdk.api.SubscriberInitSubscribeParams;
import app.newsman.sdk.api.SubscriberSaveSubscribeParams;
import app.newsman.sdk.api.SubscriberSaveUnsubscribeParams;
import java.util.Map;
import java.util.Optional;

/**
 * Subscribes, unsubscribes and looks up email addresses on the list of the settings ({@code
 * newsman.list-id}).
 *
 * <pre>{@code
 * subscribers.subscribe("ana@example.org", request.getRemoteAddr());
 * subscribers.unsubscribe("ana@example.org", request.getRemoteAddr());
 * Optional<Map<String, Object>> ana = subscribers.find("ana@example.org");
 * }</pre>
 *
 * <p>For everything else NewsMAN does with subscribers (segments, tags, properties, another
 * list), call {@code client.subscriber()}. This object cannot be changed and is safe for use by
 * many threads at once.
 */
public final class NewsmanSubscribers {
  // subscriber.getByEmail answers with this code when the list has no such address.
  private static final int CODE_NO_SUCH_SUBSCRIBER = 121;

  private final NewsmanClient client;
  private final long listId;

  /**
   * Makes the helper.
   *
   * @param client the client that makes the calls
   * @param listId the list
   * @throws InvalidArgumentException when there is no client
   */
  public NewsmanSubscribers(NewsmanClient client, long listId) {
    if (client == null) {
      throw new InvalidArgumentException("NewsmanSubscribers needs a client.");
    }
    this.client = client;
    this.listId = listId;
  }

  /**
   * The list the helper works on.
   *
   * @return the list id
   */
  public long listId() {
    return listId;
  }

  /**
   * Subscribes an address to the list at once ({@code subscriber.saveSubscribe}). An address
   * that had unsubscribed is subscribed again.
   *
   * @param email the address
   * @param ip the IP address of the person who subscribes
   * @return what NewsMAN answered: the subscriber id
   * @throws NewsmanException when the call fails
   */
  public Result subscribe(String email, String ip) {
    return subscribe(email, ip, null, null, null);
  }

  /**
   * Subscribes an address to the list at once, with the name and other fields of the person.
   *
   * @param email the address
   * @param ip the IP address of the person who subscribes
   * @param firstname the first name; null to leave it as it is
   * @param lastname the last name; null to leave it as it is
   * @param props other fields of the subscriber, by name; null for none
   * @return what NewsMAN answered: the subscriber id
   * @throws NewsmanException when the call fails
   */
  public Result subscribe(
      String email, String ip, String firstname, String lastname, Map<String, ?> props) {
    SubscriberSaveSubscribeParams.Builder params =
        SubscriberSaveSubscribeParams.builder().listId(listId).email(email).ip(ip);
    if (firstname != null) {
      params.firstname(firstname);
    }
    if (lastname != null) {
      params.lastname(lastname);
    }
    if (props != null) {
      params.props(props);
    }
    return client.subscriber().saveSubscribe(params.build());
  }

  /**
   * Asks an address to confirm before it is subscribed (double opt-in, {@code
   * subscriber.initSubscribe}): NewsMAN sends the confirmation email.
   *
   * @param email the address
   * @param ip the IP address of the person who subscribes
   * @param firstname the first name; null for none
   * @param lastname the last name; null for none
   * @param props other fields of the subscriber, by name; null for none
   * @return what NewsMAN answered: the id of the action
   * @throws NewsmanException when the call fails
   */
  public Result subscribeWithConfirmation(
      String email, String ip, String firstname, String lastname, Map<String, ?> props) {
    SubscriberInitSubscribeParams.Builder params =
        SubscriberInitSubscribeParams.builder().listId(listId).email(email).ip(ip);
    if (firstname != null) {
      params.firstname(firstname);
    }
    if (lastname != null) {
      params.lastname(lastname);
    }
    if (props != null) {
      params.props(props);
    }
    return client.subscriber().initSubscribe(params.build());
  }

  /**
   * Unsubscribes an address from the list at once ({@code subscriber.saveUnsubscribe}).
   *
   * @param email the address
   * @param ip the IP address of the person who unsubscribes
   * @return what NewsMAN answered: the subscriber id
   * @throws NewsmanException when the call fails, also when the list has no such address
   */
  public Result unsubscribe(String email, String ip) {
    return client
        .subscriber()
        .saveUnsubscribe(
            SubscriberSaveUnsubscribeParams.builder().listId(listId).email(email).ip(ip).build());
  }

  /**
   * Looks an address up on the list ({@code subscriber.getByEmail}).
   *
   * @param email the address
   * @return the subscriber as NewsMAN describes it ({@code subscriber_id}, {@code email}, {@code
   *     status}, {@code firstname}, ...); empty when the list has no such address
   * @throws NewsmanException when the call fails for another reason
   */
  public Optional<Map<String, Object>> find(String email) {
    Result answer;
    try {
      answer =
          client
              .subscriber()
              .getByEmail(SubscriberGetByEmailParams.builder().listId(listId).email(email).build());
    } catch (ApiException e) {
      if (e.code() == CODE_NO_SUCH_SUBSCRIBER) {
        return Optional.empty();
      }
      throw e;
    }
    return Optional.ofNullable(answer.asMap());
  }

  /** The list; never the API key. */
  @Override
  public String toString() {
    return "NewsmanSubscribers{listId: " + listId + "}";
  }
}
