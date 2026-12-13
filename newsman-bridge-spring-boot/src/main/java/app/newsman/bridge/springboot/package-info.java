/**
 * NewsMAN for Spring Boot: the API client from the settings {@code newsman.*}, a {@code
 * JavaMailSender} that sends through NewsMAN, a webhook endpoint that publishes Spring
 * application events, the services of the SDK as beans, the remarketing tracking script, a health
 * indicator and a rate limiter shared through Redis.
 *
 * <p>Everything is wired by auto-configuration: add the dependency and set {@code
 * newsman.api-key}.
 */
package app.newsman.bridge.springboot;
