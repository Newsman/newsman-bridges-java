package app.newsman.bridge.quarkus;

/**
 * A bean of the bridge was asked for while the setting it needs is not there: the API key for
 * the client, the list id for the mailer. The message names the setting; it never holds a key.
 */
public final class NewsmanNotConfiguredException extends IllegalStateException {
  private static final long serialVersionUID = 1L;

  /**
   * Makes the exception.
   *
   * @param message what is missing and where it is set
   */
  public NewsmanNotConfiguredException(String message) {
    super(message);
  }
}
