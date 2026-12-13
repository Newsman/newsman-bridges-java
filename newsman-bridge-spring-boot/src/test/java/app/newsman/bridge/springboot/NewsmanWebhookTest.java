package app.newsman.bridge.springboot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.assertj.AssertableWebApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.ContextConsumer;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

class NewsmanWebhookTest {
  private static final String SECRET = "a-long-random-text";
  private static final String URL = "/newsman/webhook?secret=" + SECRET;
  private static final String TWO_EVENTS =
      "[{\"type\":\"unsub\",\"data\":{\"email\":\"ana@example.org\"}},"
          + "{\"type\":\"bounce\",\"data\":{\"email\":\"john@example.org\"}}]";

  private final WebApplicationContextRunner runner =
      new WebApplicationContextRunner()
          .withConfiguration(
              AutoConfigurations.of(
                  NewsmanAutoConfiguration.class, NewsmanWebhookAutoConfiguration.class))
          .withUserConfiguration(Mvc.class, Listener.class)
          .withPropertyValues("newsman.webhook.enabled=true", "newsman.webhook.secret=" + SECRET);

  @Test
  void aFormCallWithTheRightSecretPublishesEachEventInOrder() {
    runner.run(
        mvc(
            (mockMvc, listener) -> {
              mockMvc.perform(form(URL, TWO_EVENTS)).andExpect(status().isOk());

              assertThat(listener.seen)
                  .containsExactly("unsub ana@example.org", "bounce john@example.org");
              assertThat(listener.unsubscribes).containsExactly("ana@example.org");
            }));
  }

  @Test
  void aJsonCallIsReadToo() {
    runner.run(
        mvc(
            (mockMvc, listener) -> {
              mockMvc
                  .perform(
                      post(URL)
                          .contentType(MediaType.APPLICATION_JSON)
                          .content("{\"newsman_events\":" + TWO_EVENTS + "}"))
                  .andExpect(status().isOk());
              mockMvc
                  .perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(TWO_EVENTS))
                  .andExpect(status().isOk());

              assertThat(listener.seen).hasSize(4);
            }));
  }

  @Test
  void aWrongOrMissingSecretIsRefused() {
    runner.run(
        mvc(
            (mockMvc, listener) -> {
              mockMvc
                  .perform(form("/newsman/webhook?secret=wrong", TWO_EVENTS))
                  .andExpect(status().isForbidden())
                  .andExpect(content().string("Forbidden\n"))
                  .andExpect(header().string("X-Content-Type-Options", "nosniff"));
              mockMvc
                  .perform(form("/newsman/webhook", TWO_EVENTS))
                  .andExpect(status().isForbidden());
              // The secret counts only in the URL, not as a field of the body.
              mockMvc
                  .perform(
                      post("/newsman/webhook")
                          .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                          .content("secret=" + SECRET + "&newsman_events=" + encode(TWO_EVENTS)))
                  .andExpect(status().isForbidden());

              assertThat(listener.seen).isEmpty();
            }));
  }

  @Test
  void aBodyLargerThanTheLimitIsRefused() {
    runner
        .withPropertyValues("newsman.webhook.max-bytes=100")
        .run(
            mvc(
                (mockMvc, listener) -> {
                  String large =
                      "[{\"type\":\"unsub\",\"data\":{\"email\":\"" + "a".repeat(200) + "\"}}]";
                  mockMvc
                      .perform(form(URL, large))
                      .andExpect(status().is(413))
                      .andExpect(
                          content()
                              .string("The webhook request is larger than the accepted size.\n"));
                  // The same when a filter in front already read the form.
                  mockMvc
                      .perform(
                          post(URL)
                              .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                              .param("newsman_events", large))
                      .andExpect(status().is(413));

                  assertThat(listener.seen).isEmpty();
                }));
  }

  @Test
  void aBodyThatHoldsNoListOfEventsIsABadRequest() {
    runner.run(
        mvc(
            (mockMvc, listener) -> {
              mockMvc.perform(form(URL, "not json")).andExpect(status().isBadRequest());
              mockMvc.perform(form(URL, "42")).andExpect(status().isBadRequest());
              assertThat(listener.seen).isEmpty();
            }));
  }

  @Test
  void aCallWithoutEventsIsAnsweredOkWithNothingPublished() {
    runner.run(
        mvc(
            (mockMvc, listener) -> {
              mockMvc.perform(post(URL)).andExpect(status().isOk());
              mockMvc
                  .perform(
                      post(URL)
                          .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                          .content("other=1"))
                  .andExpect(status().isOk());
              assertThat(listener.seen).isEmpty();
            }));
  }

  @Test
  void aListenerThatThrowsMakesTheCallFailSoNewsmanSendsItAgain() {
    runner.run(
        mvc(
            (mockMvc, listener) -> {
              listener.failOn = "unsub";
              mockMvc
                  .perform(form(URL, TWO_EVENTS))
                  .andExpect(status().isInternalServerError())
                  .andExpect(content().string("An event could not be handled.\n"));

              // The events after the one that failed are not published.
              assertThat(listener.seen).containsExactly("unsub ana@example.org");
            }));
  }

  @Test
  void theFieldsTheContainerAlreadyReadAreUsedWhenTheBodyIsGone() {
    runner.run(
        mvc(
            (mockMvc, listener) -> {
              mockMvc
                  .perform(
                      post(URL)
                          .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                          .param("newsman_events", TWO_EVENTS))
                  .andExpect(status().isOk());
              assertThat(listener.seen).hasSize(2);
            }));
  }

  @Test
  void onlyPostIsAnswered() {
    runner.run(
        mvc(
            (mockMvc, listener) ->
                mockMvc
                    .perform(get(URL))
                    .andExpect(status().isMethodNotAllowed())
                    .andExpect(header().string("Allow", "POST"))));
  }

  @Test
  void thePathCanBeChangedAndWinsOverAControllerOfTheApplication() {
    runner
        .withUserConfiguration(SamePathController.class)
        .withPropertyValues("newsman.webhook.path=hooks/newsman")
        .run(
            mvc(
                (mockMvc, listener) -> {
                  mockMvc
                      .perform(form("/hooks/newsman?secret=" + SECRET, TWO_EVENTS))
                      .andExpect(status().isOk())
                      .andExpect(content().string(""));
                  mockMvc.perform(form(URL, TWO_EVENTS)).andExpect(status().isNotFound());
                  assertThat(listener.seen).hasSize(2);
                }));
  }

  @Test
  void itWorksWithSpringBootsOwnMvcConfiguration() {
    new WebApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(BootLine.webMvcAutoConfigurations()))
        .withConfiguration(
            AutoConfigurations.of(
                NewsmanAutoConfiguration.class, NewsmanWebhookAutoConfiguration.class))
        .withUserConfiguration(Listener.class)
        .withPropertyValues("newsman.webhook.enabled=true", "newsman.webhook.secret=" + SECRET)
        .run(
            mvc(
                (mockMvc, listener) -> {
                  mockMvc.perform(form(URL, TWO_EVENTS)).andExpect(status().isOk());
                  mockMvc
                      .perform(form("/newsman/webhook?secret=no", TWO_EVENTS))
                      .andExpect(status().isForbidden());
                  assertThat(listener.seen).hasSize(2);
                }));
  }

  @Test
  void itIsOffByDefaultAndWithoutASecret() {
    WebApplicationContextRunner bare =
        new WebApplicationContextRunner()
            .withConfiguration(
                AutoConfigurations.of(
                    NewsmanAutoConfiguration.class, NewsmanWebhookAutoConfiguration.class))
            .withUserConfiguration(Mvc.class, Listener.class);
    bare.withPropertyValues("newsman.webhook.secret=" + SECRET)
        .run(
            context -> {
              assertThat(context).doesNotHaveBean(NewsmanWebhookEndpoint.class);
              MockMvcBuilders.webAppContextSetup(context)
                  .build()
                  .perform(form(URL, TWO_EVENTS))
                  .andExpect(status().isNotFound());
            });
    bare.withPropertyValues("newsman.webhook.enabled=true", "newsman.webhook.secret=")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).doesNotHaveBean(NewsmanWebhookEndpoint.class);
            });
    bare.withPropertyValues("newsman.webhook.enabled=true")
        .run(context -> assertThat(context).doesNotHaveBean(NewsmanWebhookEndpoint.class));
  }

  @Test
  void anApplicationThatIsNotAWebApplicationHasNoEndpoint() {
    new ApplicationContextRunner()
        .withConfiguration(
            AutoConfigurations.of(
                NewsmanAutoConfiguration.class, NewsmanWebhookAutoConfiguration.class))
        .withPropertyValues("newsman.webhook.enabled=true", "newsman.webhook.secret=" + SECRET)
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).doesNotHaveBean(NewsmanWebhookEndpoint.class);
            });
  }

  @Test
  void theSecretIsNeverInToString() {
    NewsmanWebhookEndpoint endpoint = new NewsmanWebhookEndpoint(SECRET, 0, event -> {});
    assertThat(endpoint.toString()).doesNotContain(SECRET).contains("5000000");
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> new NewsmanWebhookEndpoint("", 0, event -> {}))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private interface Check {
    void run(MockMvc mockMvc, Listener listener) throws Exception;
  }

  private static ContextConsumer<AssertableWebApplicationContext> mvc(Check check) {
    return context -> {
      assertThat(context).hasNotFailed();
      check.run(
          MockMvcBuilders.webAppContextSetup(context).build(), context.getBean(Listener.class));
    };
  }

  private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder form(
      String url, String events) {
    return post(url)
        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
        .content("newsman_events=" + encode(events));
  }

  private static String encode(String text) {
    return URLEncoder.encode(text, StandardCharsets.UTF_8);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableWebMvc
  static class Mvc {}

  static class Listener {
    final List<String> seen = new ArrayList<>();
    final List<String> unsubscribes = new ArrayList<>();
    String failOn;

    @EventListener
    void onNewsman(NewsmanWebhookEvent webhook) {
      seen.add(webhook.type() + " " + webhook.event().email());
      if (webhook.type().equals(failOn)) {
        throw new IllegalStateException("The database is away.");
      }
    }

    @EventListener(condition = "#root.event.type() == 'unsub'")
    void onUnsubscribe(NewsmanWebhookEvent webhook) {
      unsubscribes.add(webhook.event().email());
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class SamePathController {
    @Bean
    Hooks hooks() {
      return new Hooks();
    }
  }

  @RestController
  static class Hooks {
    @PostMapping("/hooks/newsman")
    String taken() {
      return "the controller of the application";
    }
  }
}
