package app.newsman.bridge.quarkus;

/** The version of the bridge. */
public final class BridgeVersion {
  /** The version of the bridge. */
  public static final String VERSION = "1.0.0";

  /** What the bridge adds to the User-Agent header of the API calls. */
  public static final String USER_AGENT = "newsman-bridge-quarkus/" + VERSION;

  private BridgeVersion() {}
}
