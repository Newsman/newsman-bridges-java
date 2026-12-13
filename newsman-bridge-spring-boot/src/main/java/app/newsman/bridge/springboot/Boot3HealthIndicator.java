package app.newsman.bridge.springboot;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;

/** The health indicator {@code newsman} of Spring Boot 3.5. */
final class Boot3HealthIndicator implements HealthIndicator {
  private final NewsmanHealthCheck check;

  Boot3HealthIndicator(NewsmanHealthCheck check) {
    this.check = check;
  }

  @Override
  public Health health() {
    NewsmanHealthCheck.Outcome outcome = check.check();
    return Health.status(outcome.status).withDetails(outcome.details).build();
  }
}
