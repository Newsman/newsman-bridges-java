package app.newsman.bridge.quarkus.deployment;

import app.newsman.sdk.testing.MockApi;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

/** Puts the SDK's fake API in place of NewsMAN, as the test of an application does. */
@Singleton
public class MockTransport {
  @Produces
  @Singleton
  MockApi mockApi() {
    return new MockApi();
  }
}
