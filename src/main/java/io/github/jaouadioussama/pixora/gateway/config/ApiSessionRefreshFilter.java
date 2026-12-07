package io.github.jaouadioussama.pixora.gateway.config;

import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.oauth2.client.ClientAuthorizationException;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.ReactiveOAuth2AuthorizedClientManager;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import org.springframework.web.server.WebSession;
import reactor.core.publisher.Mono;

/**
 * Makes sure a signed-in {@code /api/**} call still has a valid token, refreshing it when it is
 * about to end. When Keycloak refuses the refresh, its session is over: the Pixora session ends too
 * and the call gets {@code 401}. This gives the Pixora session the absolute lifetime of Keycloak's
 * SSO session (authentication.md, section 9).
 */
class ApiSessionRefreshFilter implements WebFilter {

  private final ReactiveOAuth2AuthorizedClientManager clients;
  private final ProblemJsonResponses problems;

  ApiSessionRefreshFilter(
      ReactiveOAuth2AuthorizedClientManager clients, ProblemJsonResponses problems) {
    this.clients = clients;
    this.problems = problems;
  }

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
    if (!exchange.getRequest().getPath().value().startsWith("/api/")) {
      return chain.filter(exchange);
    }
    return ReactiveSecurityContextHolder.getContext()
        .flatMap(context ->
            clients.authorize(
                OAuth2AuthorizeRequest.withClientRegistrationId("keycloak")
                    .principal(context.getAuthentication())
                    .attribute(ServerWebExchange.class.getName(), exchange)
                    .build()))
        .then(Mono.just(true))
        .onErrorReturn(ClientAuthorizationException.class, false)
        .flatMap(refreshed -> refreshed ? chain.filter(exchange) : endSession(exchange));
  }

  private Mono<Void> endSession(ServerWebExchange exchange) {
    return exchange
        .getSession()
        .flatMap(WebSession::invalidate)
        .then(problems.unauthenticated(exchange));
  }
}
