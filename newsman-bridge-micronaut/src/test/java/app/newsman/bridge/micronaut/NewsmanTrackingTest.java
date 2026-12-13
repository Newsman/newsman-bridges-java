package app.newsman.bridge.micronaut;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.micronaut.context.ApplicationContext;
import io.micronaut.context.exceptions.BeanInstantiationException;
import org.junit.jupiter.api.Test;

class NewsmanTrackingTest {
  @Test
  void withoutARemarketingIdNothingIsPrinted() {
    try (ApplicationContext context = Support.context()) {
      NewsmanTracking tracking = context.getBean(NewsmanTracking.class);

      assertFalse(tracking.isEnabled());
      assertEquals("", tracking.render());
      assertEquals("", tracking.render("abc"));
      assertThrows(IllegalStateException.class, tracking::script);
    }
  }

  @Test
  void theScriptCarriesTheRemarketingIdOfTheSettings() {
    try (ApplicationContext context =
        Support.context("newsman.tracking.remarketing-id", "11-22-33-abcdef")) {
      NewsmanTracking tracking = context.getBean(NewsmanTracking.class);

      assertTrue(tracking.isEnabled());
      assertEquals("11-22-33-abcdef", tracking.remarketingId());
      String html = tracking.render();
      assertTrue(html.startsWith("<script"), html);
      assertTrue(html.contains("11-22-33-abcdef"), html);
      assertFalse(html.contains("nonce"), html);
    }
  }

  @Test
  void theScriptCarriesTheNonceOfThePage() {
    try (ApplicationContext context =
        Support.context("newsman.tracking.remarketing-id", "11-22-33-abcdef")) {
      String html = context.getBean(NewsmanTracking.class).render("r4nd0m");

      assertTrue(html.contains("nonce=\"r4nd0m\""), html);
    }
  }

  @Test
  void everyCallGivesAScriptOfItsOwn() {
    try (ApplicationContext context =
        Support.context("newsman.tracking.remarketing-id", "11-22-33-abcdef")) {
      NewsmanTracking tracking = context.getBean(NewsmanTracking.class);

      assertNotSame(tracking.script(), tracking.script());
    }
  }

  @Test
  void theFourPartsMakeTheRemarketingIdWithTheListOfTheBridge() {
    try (ApplicationContext context =
        Support.context(
            "newsman.list-id", "12345",
            "newsman.tracking.site-id", "11",
            "newsman.tracking.form-id", "33",
            "newsman.tracking.control-list-hash", "abcdef")) {
      assertEquals("11-12345-33-abcdef", context.getBean(NewsmanTracking.class).remarketingId());
    }
  }

  @Test
  void theScriptHostAndTheCurrencyOfTheSettingsAreUsed() {
    try (ApplicationContext context =
        Support.context(
            "newsman.tracking.remarketing-id", "11-22-33-abcdef",
            "newsman.tracking.script-host", "https://t.example.org",
            "newsman.tracking.currency", "EUR")) {
      String html = context.getBean(NewsmanTracking.class).render();

      assertTrue(html.contains("t.example.org"), html);
      assertTrue(html.contains("EUR"), html);
    }
  }

  @Test
  void aRemarketingIdOfTheWrongShapeStopsTheBean() {
    try (ApplicationContext context =
        Support.context("newsman.tracking.remarketing-id", "not an id")) {
      assertThrows(
          BeanInstantiationException.class, () -> context.getBean(NewsmanTracking.class));
    }
  }
}
