package app.newsman.bridge.quarkus.deployment;

import io.quarkus.test.QuarkusExtensionTest;

/** Starts a small Quarkus application with the extension, on a free port of 127.0.0.1. */
final class TestApp {
  private TestApp() {}

  static QuarkusExtensionTest with(Class<?>... classes) {
    return new QuarkusExtensionTest()
        // The helper too: the test class is loaded again inside the application.
        .withApplicationRoot(jar -> jar.addClasses(classes).addClass(TestApp.class))
        .overrideConfigKey("quarkus.http.host", "127.0.0.1")
        .overrideConfigKey("quarkus.http.test-port", "0");
  }
}
