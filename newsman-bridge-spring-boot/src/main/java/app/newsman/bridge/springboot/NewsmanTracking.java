package app.newsman.bridge.springboot;

import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.tracking.TrackingScript;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Makes the NewsMAN Remarketing tracking script of a page from the settings {@code
 * newsman.tracking.*}. The bean is named {@code newsmanTracking}, so a Thymeleaf template prints
 * the script before the closing body tag with:
 *
 * <pre>{@code
 * <th:block th:utext="${@newsmanTracking.render()}"></th:block>
 * }</pre>
 *
 * <p>A page that reports more than the page view adds it to a script of its own:
 *
 * <pre>{@code
 * model.addAttribute("newsmanScript",
 *     tracking.script(nonce).viewProduct(Map.of("id", "S-003", "name", "Jacket", "price", "249")));
 * // in the template: <th:block th:utext="${newsmanScript.render()}"></th:block>
 * }</pre>
 *
 * <p>Every call gives a new script: a script belongs to one page view. This object cannot be
 * changed and is safe for use by many threads at once.
 */
public final class NewsmanTracking {
  private final String remarketingId;
  private final String scriptHost;
  private final String currency;

  /**
   * Reads the settings. The remarketing id is {@code newsman.tracking.remarketing-id}, or the
   * four parts {@code site-id}, {@code list-id} (default {@code newsman.list-id}), {@code
   * form-id} and {@code control-list-hash}.
   *
   * @param properties the settings of the bridge
   * @throws InvalidArgumentException when the remarketing id or the script host is set and
   *     cannot be used
   */
  public NewsmanTracking(NewsmanProperties properties) {
    NewsmanProperties.Tracking settings = properties.getTracking();
    this.scriptHost = NewsmanProperties.text(settings.getScriptHost());
    this.currency = NewsmanProperties.text(settings.getCurrency());
    String id = NewsmanProperties.text(settings.getRemarketingId());
    if (id.isEmpty() && !NewsmanProperties.text(settings.getSiteId()).isEmpty()) {
      String list = NewsmanProperties.text(settings.getListId());
      if (list.isEmpty() && properties.getListId() != null) {
        list = properties.getListId().toString();
      }
      Map<String, String> parts = new LinkedHashMap<>();
      parts.put("site_id", NewsmanProperties.text(settings.getSiteId()));
      parts.put("list_id", list);
      parts.put("form_id", NewsmanProperties.text(settings.getFormId()));
      parts.put("control_list_hash", NewsmanProperties.text(settings.getControlListHash()));
      id = TrackingScript.fromSettings(parts).remarketingId();
    }
    this.remarketingId = id;
    if (!id.isEmpty()) {
      // A wrong id or host stops the application at start, not at the first page view.
      script();
    }
  }

  /**
   * Tells whether a remarketing id is set.
   *
   * @return true when {@link #script()} can make a script
   */
  public boolean isEnabled() {
    return !remarketingId.isEmpty();
  }

  /**
   * The remarketing id the scripts report to.
   *
   * @return the remarketing id; empty when none is set
   */
  public String remarketingId() {
    return remarketingId;
  }

  /**
   * A new script for one page view, with the script host and the currency of the settings. Add
   * the events of the page to it, then print {@code render()}.
   *
   * @return the script
   * @throws IllegalStateException when no remarketing id is set
   */
  public TrackingScript script() {
    if (remarketingId.isEmpty()) {
      throw new IllegalStateException(
          "The tracking script needs newsman.tracking.remarketing-id: the id from the NewsMAN"
              + " account, Settings > Remarketing.");
    }
    TrackingScript script = TrackingScript.of(remarketingId);
    if (!scriptHost.isEmpty()) {
      script.scriptHost(scriptHost);
    }
    if (!currency.isEmpty()) {
      script.currency(currency);
    }
    return script;
  }

  /**
   * A new script for one page view that carries the nonce of the page's Content Security Policy.
   *
   * @param nonce the nonce of this page view; null or empty for none
   * @return the script
   * @throws IllegalStateException when no remarketing id is set
   */
  public TrackingScript script(String nonce) {
    return script().nonce(nonce);
  }

  /**
   * The script element of a page that reports a page view and nothing else.
   *
   * @return the HTML, to print without escaping; empty when no remarketing id is set
   */
  public String render() {
    return render(null);
  }

  /**
   * The script element of a page that reports a page view and nothing else, with the nonce of
   * the page's Content Security Policy.
   *
   * @param nonce the nonce of this page view; null or empty for none
   * @return the HTML, to print without escaping; empty when no remarketing id is set
   */
  public String render(String nonce) {
    return remarketingId.isEmpty() ? "" : script(nonce).render();
  }

  /** The remarketing id. */
  @Override
  public String toString() {
    return "NewsmanTracking{remarketingId: " + remarketingId + "}";
  }
}
