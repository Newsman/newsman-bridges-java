package app.newsman.bridge.springboot;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootVersion;

/** The build promises a class path: the Spring Boot asked for, and none of the other line. */
class SpringBootLineTest {
  @Test
  void theTestsRunAgainstTheSpringBootVersionTheBuildAskedFor() {
    assertThat(SpringBootVersion.getVersion()).isEqualTo(System.getProperty("spring-boot.version"));
  }

  @Test
  void onlyTheHealthClassesOfThisLineAreOnTheClassPath() {
    assertThat(BootLine.isPresent(BootLine.HEALTH_INDICATOR_3)).isEqualTo(!BootLine.BOOT4);
    assertThat(BootLine.isPresent(BootLine.HEALTH_INDICATOR_4)).isEqualTo(BootLine.BOOT4);
  }

  @Test
  void theVersionOfTheBridgeIsTheOneOfTheBuild() {
    assertThat(BridgeVersion.VERSION).isEqualTo(System.getProperty("bridge.version"));
    assertThat(new NewsmanProperties().getUserAgentSuffix()).isEqualTo(BridgeVersion.USER_AGENT);
  }
}
