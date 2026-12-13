package app.newsman.bridge.micronaut;

/** The version of the bridge. */
public final class BridgeVersion {
  /** The version of the bridge. */
  public static final String VERSION = "1.0.0";

  /** What the bridge adds to the User-Agent header of the API calls. */
  public static final String USER_AGENT = "newsman-bridge-micronaut/" + VERSION;

  private BridgeVersion() {}
}
