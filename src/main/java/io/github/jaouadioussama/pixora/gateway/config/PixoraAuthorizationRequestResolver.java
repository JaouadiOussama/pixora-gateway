package io.github.jaouadioussama.pixora.gateway.config;

import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.server.DefaultServerOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.server.ServerOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Starts the authorization code flow for the two ways in (authentication.md, sections 3 and 6).
 *
 * <ul>
 *   <li>{@code /oauth2/authorization/{registrationId}} adds {@code prompt=login}, so Keycloak asks
 *       for the password even when its own SSO session is still alive after the Pixora session has
 *       expired.
 *   <li>{@code /oauth2/signup/{registrationId}} adds {@code prompt=create}, so Keycloak opens its
 *       registration form. The rest of the flow (state, nonce, PKCE, callback) is the login's.
 * </ul>
 *
 * The gateway sets {@code prompt} on both; a {@code prompt} in the browser's query is ignored.
 */
class PixoraAuthorizationRequestResolver implements ServerOAuth2AuthorizationRequestResolver {

  private final DefaultServerOAuth2AuthorizationRequestResolver login;
  private final DefaultServerOAuth2AuthorizationRequestResolver signUp;

  PixoraAuthorizationRequestResolver(ReactiveClientRegistrationRepository registrations) {
    this.login = new DefaultServerOAuth2AuthorizationRequestResolver(registrations);
    this.login.setAuthorizationRequestCustomizer(request -> withPrompt(request, "login"));
    this.signUp =
        new DefaultServerOAuth2AuthorizationRequestResolver(
            registrations,
            ServerWebExchangeMatchers.pathMatchers("/oauth2/signup/{registrationId}"));
    this.signUp.setAuthorizationRequestCustomizer(request -> withPrompt(request, "create"));
  }

  @Override
  public Mono<OAuth2AuthorizationRequest> resolve(ServerWebExchange exchange) {
    // The sign-up resolver only answers its own path, so the login one gets the other requests.
    return signUp.resolve(exchange).switchIfEmpty(Mono.defer(() -> login.resolve(exchange)));
  }

  @Override
  public Mono<OAuth2AuthorizationRequest> resolve(
      ServerWebExchange exchange, String clientRegistrationId) {
    return login.resolve(exchange, clientRegistrationId);
  }

  private static void withPrompt(OAuth2AuthorizationRequest.Builder request, String prompt) {
    request.additionalParameters(parameters -> parameters.put("prompt", prompt));
  }
}
