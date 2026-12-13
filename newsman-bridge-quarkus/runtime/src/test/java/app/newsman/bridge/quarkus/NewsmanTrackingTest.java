package app.newsman.bridge.quarkus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import app.newsman.sdk.InvalidArgumentException;
import app.newsman.sdk.tracking.TrackingScript;
import org.junit.jupiter.api.Test;

class NewsmanTrackingTest {
  @Test
  void withoutARemarketingIdNothingIsPrinted() {
    NewsmanTracking tracking = new NewsmanTracking(Settings.of());

    assertFalse(tracking.isEnabled());
    assertEquals("", tracking.render());
    assertEquals("", tracking.render("abc"));
    IllegalStateException e = assertThrows(IllegalStateException.class, tracking::script);
    assertTrue(e.getMessage().contains("quarkus.newsman.tracking.remarketing-id"));
  }

  @Test
  void theScriptCarriesTheIdTheNonceTheHostAndTheCurrency() {
    NewsmanTracking tracking =
        new NewsmanTracking(
            Settings.of(
                "tracking.remarketing-id", "1-12345-7-abcdef",
                "tracking.script-host", "https://t.example.org/",
                "tracking.currency", "EUR"));

    assertTrue(tracking.isEnabled());
    assertEquals("1-12345-7-abcdef", tracking.remarketingId());
    String html = tracking.render("n0nce");
    assertTrue(html.startsWith("<script"), html);
    assertTrue(html.contains("nonce=\"n0nce\""), html);
    assertTrue(html.contains("1-12345-7-abcdef"), html);
    assertTrue(html.contains("https://t.example.org"), html);
    assertTrue(html.contains("EUR"), html);
    assertFalse(tracking.render().contains("nonce="));
  }

  @Test
  void everyCallGivesANewScript() {
    NewsmanTracking tracking =
        new NewsmanTracking(Settings.of("tracking.remarketing-id", "1-12345-7-abcdef"));

    TrackingScript first = tracking.script();
    assertNotSame(first, tracking.script());
    assertEquals(
        TrackingScript.of("1-12345-7-abcdef").nonce("x").render(), tracking.script("x").render());
  }

  @Test
  void theIdIsMadeOfItsFourPartsWithTheListOfTheBridge() {
    NewsmanTracking tracking =
        new NewsmanTracking(
            Settings.of(
                "list-id", "12345",
                "tracking.site-id", "1",
                "tracking.form-id", "7",
                "tracking.control-list-hash", "abcdef"));

    assertEquals("1-12345-7-abcdef", tracking.remarketingId());
    assertEquals(
        "1-999-7-abcdef",
        new NewsmanTracking(
                Settings.of(
                    "list-id", "12345",
                    "tracking.site-id", "1",
                    "tracking.list-id", "999",
                    "tracking.form-id", "7",
                    "tracking.control-list-hash", "abcdef"))
            .remarketingId());
  }

  @Test
  void aWrongIdIsToldWhenTheBeanIsMade() {
    assertThrows(
        InvalidArgumentException.class,
        () -> new NewsmanTracking(Settings.of("tracking.remarketing-id", "not an id")));
    assertThrows(
        InvalidArgumentException.class,
        () -> new NewsmanTracking(Settings.of("tracking.site-id", "1")));
  }
}
