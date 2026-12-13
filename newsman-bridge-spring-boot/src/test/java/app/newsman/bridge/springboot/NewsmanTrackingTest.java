package app.newsman.bridge.springboot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.newsman.sdk.tracking.TrackingScript;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class NewsmanTrackingTest {
  private static final String ID = "12345-1234-000000000000000000000000-0123456789abcdef";

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(NewsmanAutoConfiguration.class));

  @Test
  void theBeanIsNamedForUseInTemplatesAndMakesAFreshScriptEachTime() {
    runner
        .withPropertyValues("newsman.tracking.remarketing-id=" + ID)
        .run(
            context -> {
              NewsmanTracking tracking = context.getBean("newsmanTracking", NewsmanTracking.class);
              assertThat(tracking.isEnabled()).isTrue();
              TrackingScript first = tracking.script();
              TrackingScript second = tracking.script();
              assertThat(first).isNotSameAs(second);
              assertThat(first.render()).isEqualTo(TrackingScript.of(ID).render());
              assertThat(tracking.render()).isEqualTo(first.render());

              first.viewProduct(Map.of("id", "S-003"));
              assertThat(second.render()).doesNotContain("S-003");
            });
  }

  @Test
  void theNonceTheScriptHostAndTheCurrencyAreSet() {
    runner
        .withPropertyValues(
            "newsman.tracking.remarketing-id=" + ID,
            "newsman.tracking.script-host=https://t.example.org/",
            "newsman.tracking.currency=RON")
        .run(
            context -> {
              NewsmanTracking tracking = context.getBean(NewsmanTracking.class);
              String html = tracking.script("abc\"123").render();
              assertThat(html).startsWith("<script nonce=\"abc&quot;123\">");
              assertThat(html).contains("https://t.example.org").contains("\"RON\"");
              assertThat(tracking.render("n1")).startsWith("<script nonce=\"n1\">");
              assertThat(tracking.script().render()).startsWith("<script>");
            });
  }

  @Test
  void theFourPartsOfTheIdCanBeSetOneByOne() {
    runner
        .withPropertyValues(
            "newsman.list-id=1234",
            "newsman.tracking.site-id=12345",
            "newsman.tracking.form-id=000000000000000000000000",
            "newsman.tracking.control-list-hash=0123456789abcdef")
        .run(
            context ->
                assertThat(context.getBean(NewsmanTracking.class).remarketingId()).isEqualTo(ID));
    runner
        .withPropertyValues(
            "newsman.list-id=1",
            "newsman.tracking.site-id=12345",
            "newsman.tracking.list-id=1234",
            "newsman.tracking.form-id=000000000000000000000000",
            "newsman.tracking.control-list-hash=0123456789abcdef")
        .run(
            context ->
                assertThat(context.getBean(NewsmanTracking.class).remarketingId()).isEqualTo(ID));
  }

  @Test
  void withoutAnIdTheTemplatePrintsNothingAndAScriptOfOnesOwnIsRefused() {
    runner.run(
        context -> {
          NewsmanTracking tracking = context.getBean(NewsmanTracking.class);
          assertThat(tracking.isEnabled()).isFalse();
          assertThat(tracking.render()).isEmpty();
          assertThat(tracking.render("nonce")).isEmpty();
          assertThatThrownBy(tracking::script)
              .isInstanceOf(IllegalStateException.class)
              .hasMessageContaining("newsman.tracking.remarketing-id");
        });
  }

  @Test
  void aWrongIdOrHostStopsTheApplicationAtStart() {
    runner
        .withPropertyValues("newsman.tracking.remarketing-id=not-an-id")
        .run(context -> assertThat(context).hasFailed());
    runner
        .withPropertyValues(
            "newsman.tracking.remarketing-id=" + ID,
            "newsman.tracking.script-host=http://t.example.org")
        .run(context -> assertThat(context).hasFailed());
    runner
        .withPropertyValues("newsman.tracking.site-id=12345")
        .run(context -> assertThat(context).hasFailed());
  }
}
