package app.newsman.bridge.micronaut;

import app.newsman.sdk.Transport;
import app.newsman.sdk.testing.MockApi;
import io.micronaut.context.ApplicationContext;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** What the tests share. */
final class Support {
  /** The API key of the tests. */
  static final String KEY = "1-testkey";

  private Support() {}

  /** Settings from names and values, one after another. */
  static Map<String, Object> settings(Object... namesAndValues) {
    Map<String, Object> settings = new LinkedHashMap<>();
    for (int i = 0; i < namesAndValues.length; i += 2) {
      settings.put((String) namesAndValues[i], namesAndValues[i + 1]);
    }
    return settings;
  }

  /** A started application with the settings given. */
  static ApplicationContext context(Object... namesAndValues) {
    return context(null, namesAndValues);
  }

  /** A started application whose Transport bean is the mock, with the settings given. */
  static ApplicationContext context(MockApi api, Object... namesAndValues) {
    ApplicationContext context =
        ApplicationContext.builder().properties(settings(namesAndValues)).build();
    if (api != null) {
      context.registerSingleton(Transport.class, api);
    }
    return context.start();
  }

  /** A port above 20000 nobody listens on, on 127.0.0.1. */
  static int freePort() {
    for (int i = 0; i < 200; i++) {
      int port = ThreadLocalRandom.current().nextInt(20001, 60000);
      try (ServerSocket socket = new ServerSocket(port, 1, InetAddress.getByName("127.0.0.1"))) {
        return socket.getLocalPort();
      } catch (IOException e) {
        // taken: try another one
      }
    }
    throw new IllegalStateException("No free port found.");
  }
}
