package app.newsman.bridge.springboot;

import org.springframework.boot.SpringBootVersion;

/** Which Spring Boot line the tests run against, and the names of what moved between the two. */
final class BootLine {
  static final boolean BOOT4 = SpringBootVersion.getVersion().startsWith("4.");

  static final String HEALTH_INDICATOR_3 =
      "org.springframework.boot.actuate.health.HealthIndicator";
  static final String HEALTH_INDICATOR_4 =
      "org.springframework.boot.health.contributor.HealthIndicator";

  private BootLine() {}

  /** Spring Boot's own mail auto-configuration. */
  static Class<?> mailSenderAutoConfiguration() {
    return load(
        BOOT4
            ? "org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration"
            : "org.springframework.boot.autoconfigure.mail.MailSenderAutoConfiguration");
  }

  /** Spring Boot's own Redis auto-configuration. */
  static Class<?> redisAutoConfiguration() {
    return load(
        BOOT4
            ? "org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration"
            : "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration");
  }

  /** Spring Boot's own Spring MVC auto-configurations. */
  static Class<?>[] webMvcAutoConfigurations() {
    String base =
        BOOT4
            ? "org.springframework.boot.webmvc.autoconfigure."
            : "org.springframework.boot.autoconfigure.web.servlet.";
    return new Class<?>[] {
      load(base + "DispatcherServletAutoConfiguration"), load(base + "WebMvcAutoConfiguration")
    };
  }

  /** The health indicator interface of this line. */
  static Class<?> healthIndicator() {
    return load(BOOT4 ? HEALTH_INDICATOR_4 : HEALTH_INDICATOR_3);
  }

  static boolean isPresent(String className) {
    try {
      Class.forName(className);
      return true;
    } catch (ClassNotFoundException e) {
      return false;
    }
  }

  private static Class<?> load(String className) {
    try {
      return Class.forName(className);
    } catch (ClassNotFoundException e) {
      throw new IllegalStateException(className + " is not on the test class path.", e);
    }
  }
}
