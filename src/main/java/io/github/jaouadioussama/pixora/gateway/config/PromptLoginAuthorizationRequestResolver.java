package io.github.jaouadioussama.pixora.gateway.config;

import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.server.DefaultServerOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.server.ServerOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Adds {@code prompt=login} to every authorization request, so Keycloak asks for the password even
 * when its own SSO session is still alive after the Pixora session has expired (authentication.md,
 * section 9).
 */
class PromptLoginAuthorizationRequestResolver implements ServerOAuth2AuthorizationRequestResolver {

  private final DefaultServerOAuth2AuthorizationRequestResolver delegate;

  PromptLoginAuthorizationRequestResolver(ReactiveClientRegistrationRepository registrations) {
    this.delegate = new DefaultServerOAuth2AuthorizationRequestResolver(registrations);
    this.delegate.setAuthorizationRequestCustomizer(
        request -> request.additionalParameters(parameters -> parameters.put("prompt", "login")));
  }

  @Override
  public Mono<OAuth2AuthorizationRequest> resolve(ServerWebExchange exchange) {
    return delegate.resolve(exchange);
  }

  @Override
  public Mono<OAuth2AuthorizationRequest> resolve(
      ServerWebExchange exchange, String clientRegistrationId) {
    return delegate.resolve(exchange, clientRegistrationId);
  }
}
