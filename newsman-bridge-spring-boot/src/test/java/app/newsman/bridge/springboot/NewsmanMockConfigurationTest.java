package app.newsman.bridge.springboot;

import static org.assertj.core.api.Assertions.assertThat;

import app.newsman.bridge.springboot.test.NewsmanMockConfiguration;
import app.newsman.sdk.testing.MockApi;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** The test of an application, written the way the README shows it. */
@SpringBootTest(
    classes = NewsmanMockConfigurationTest.Application.class,
    properties = {"newsman.list-id=12345", "spring.main.banner-mode=off"})
@Import(NewsmanMockConfiguration.class)
class NewsmanMockConfigurationTest {
  @Autowired MockApi newsman;
  @Autowired NewsmanSubscribers subscribers;

  @Test
  void signingUpSubscribesToTheNewsletter() {
    newsman.reply("4321");

    subscribers.subscribe("ana@example.org", "203.0.113.7");

    assertThat(newsman.lastRequest().operation()).isEqualTo("subscriber.saveSubscribe");
    assertThat(newsman.lastRequest().param("email")).isEqualTo("ana@example.org");
  }

  @Configuration(proxyBeanMethods = false)
  @EnableAutoConfiguration
  static class Application {}
}
