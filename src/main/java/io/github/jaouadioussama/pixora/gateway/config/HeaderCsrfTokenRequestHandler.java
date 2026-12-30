package io.github.jaouadioussama.pixora.gateway.config;

import org.springframework.http.HttpMethod;
import org.springframework.security.web.server.csrf.CsrfToken;
import org.springframework.security.web.server.csrf.ServerCsrfTokenRequestAttributeHandler;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Reads the CSRF token from the {@code X-XSRF-TOKEN} header only (ADR-0037, rules 5 and 6).
 * Spring's handler looks in the form first, which reads the body before the gateway can limit it.
 * The {@code _csrf} field counts only on {@code POST /logout}, the one form there is, and a form
 * that can't be read, too large or badly encoded, is a missing token.
 */
class HeaderCsrfTokenRequestHandler extends ServerCsrfTokenRequestAttributeHandler {

  @Override
  public Mono<String> resolveCsrfTokenValue(ServerWebExchange exchange, CsrfToken csrfToken) {
    if (isLogout(exchange)) {
      return super.resolveCsrfTokenValue(exchange, csrfToken)
          .onErrorResume(unreadable -> Mono.empty());
    }
    return Mono.justOrEmpty(exchange.getRequest().getHeaders().getFirst(csrfToken.getHeaderName()));
  }

  private static boolean isLogout(ServerWebExchange exchange) {
    return HttpMethod.POST.equals(exchange.getRequest().getMethod())
        && "/logout".equals(exchange.getRequest().getPath().pathWithinApplication().value());
  }
}
