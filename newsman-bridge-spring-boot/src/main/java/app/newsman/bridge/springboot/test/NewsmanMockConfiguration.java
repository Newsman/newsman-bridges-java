package app.newsman.bridge.springboot.test;

import app.newsman.sdk.testing.MockApi;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * Puts the SDK's fake API ({@link MockApi}) in place of NewsMAN in the tests of an application:
 * the client of the bridge talks to it, so nothing leaves the machine.
 *
 * <pre>{@code
 * @SpringBootTest
 * @Import(NewsmanMockConfiguration.class)
 * class SignupTest {
 *   @Autowired MockApi newsman;
 *   @Autowired SignupService signups;
 *
 *   @Test
 *   void signingUpSubscribesToTheNewsletter() {
 *     newsman.reply("4321");
 *     signups.signUp("ana@example.org", "203.0.113.7");
 *
 *     assertEquals("subscriber.saveSubscribe", newsman.lastRequest().operation());
 *     assertEquals("ana@example.org", newsman.lastRequest().param("email"));
 *   }
 * }
 * }</pre>
 *
 * <p>The mock answers what the test queued and records every call; a call nobody queued an
 * answer for fails the test. With the mock in place the client needs no {@code newsman.api-key}
 * (it uses {@link MockApi#TOKEN}) and does not wait between two tries.
 *
 * <p>Spring keeps the application context, and the mock with it, for all the tests that share
 * the context: assert on {@code lastRequest()}, or mark the test class with {@code
 * @DirtiesContext(classMode = ClassMode.BEFORE_EACH_TEST_METHOD)} to start each test with an
 * empty mock.
 */
@TestConfiguration(proxyBeanMethods = false)
public class NewsmanMockConfiguration {
  /** Makes the configuration; Spring calls it. */
  public NewsmanMockConfiguration() {}

  /**
   * The fake API: the transport of the client the bridge makes.
   *
   * @return the mock
   */
  @Bean
  public MockApi newsmanMockApi() {
    return new MockApi();
  }
}
