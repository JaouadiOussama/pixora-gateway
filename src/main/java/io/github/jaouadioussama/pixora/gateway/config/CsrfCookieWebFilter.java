package io.github.jaouadioussama.pixora.gateway.config;

import org.springframework.security.web.server.csrf.CsrfToken;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Spring creates the CSRF token only when something reads it. Reading it on every response puts the
 * {@code XSRF-TOKEN} cookie in the browser, where Angular finds it (authentication.md, section 9).
 */
class CsrfCookieWebFilter implements WebFilter {

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
    Mono<CsrfToken> token = exchange.getAttribute(CsrfToken.class.getName());
    return (token == null ? Mono.<CsrfToken>empty() : token).then(chain.filter(exchange));
  }
}
