package app.newsman.bridge.micronaut;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import io.micronaut.core.version.VersionUtils;
import org.junit.jupiter.api.Test;

/** The tests really run against the Micronaut line the build asked for. */
class MicronautLineTest {
  @Test
  void theTestsRunAgainstTheMicronautLineOfTheBuild() {
    String platform = System.getProperty("micronaut.platform.version");
    String core = VersionUtils.getMicronautVersion();
    assertNotNull(platform, "The build passes micronaut.platform.version to the tests.");
    assertNotNull(core);

    System.out.println(
        "Micronaut platform "
            + platform
            + ", micronaut-core "
            + core
            + ", Java "
            + Runtime.version().feature());
    assertEquals(major(platform), major(core));
  }

  private static String major(String version) {
    return version.substring(0, version.indexOf('.'));
  }
}
