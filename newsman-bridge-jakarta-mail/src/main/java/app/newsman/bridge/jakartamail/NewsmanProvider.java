package app.newsman.bridge.jakartamail;

import jakarta.mail.Provider;

/**
 * Tells Jakarta Mail that the protocol {@code newsman} is sent by {@link NewsmanTransport}.
 * Jakarta Mail finds this class by itself (it is a {@link java.util.ServiceLoader} service); an
 * application does not use it.
 */
public final class NewsmanProvider extends Provider {
  /** The version of the bridge. */
  static final String VERSION = "1.0.0";

  /** Makes the provider of the {@code newsman} transport. */
  public NewsmanProvider() {
    super(
        Provider.Type.TRANSPORT,
        NewsmanTransport.PROTOCOL,
        NewsmanTransport.class.getName(),
        "NewsMAN",
        VERSION);
  }
}
