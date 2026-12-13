/**
 * The NewsMAN bridge for Jakarta Mail: a transport with the protocol name {@code newsman} that
 * sends the messages of Jakarta Mail through the NewsMAN transactional API.
 */
module app.newsman.bridge.jakartamail {
  requires transitive app.newsman.sdk;
  requires transitive jakarta.mail;

  exports app.newsman.bridge.jakartamail;

  provides jakarta.mail.Provider with
      app.newsman.bridge.jakartamail.NewsmanProvider;
}
