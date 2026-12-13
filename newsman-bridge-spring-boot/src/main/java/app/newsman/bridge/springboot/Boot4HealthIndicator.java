package app.newsman.bridge.springboot;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;

/** The health indicator {@code newsman} of Spring Boot 4. */
final class Boot4HealthIndicator implements HealthIndicator {
  private final NewsmanHealthCheck check;

  Boot4HealthIndicator(NewsmanHealthCheck check) {
    this.check = check;
  }

  @Override
  public Health health() {
    NewsmanHealthCheck.Outcome outcome = check.check();
    return Health.status(outcome.status).withDetails(outcome.details).build();
  }
}
