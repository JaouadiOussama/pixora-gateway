package io.github.jaouadioussama.pixora.gateway.config;

import org.springframework.http.ResponseCookie;
import org.springframework.security.authentication.AuthenticationTrustResolver;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.web.server.authentication.logout.ServerLogoutHandler;
import org.springframework.security.web.server.csrf.CsrfToken;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Copies the session's CSRF token into the JS-readable {@code XSRF-TOKEN} cookie, where Angular
 * finds it (authentication.md, section 9). The token itself stays in the Redis session, so a
 * planted cookie gets nowhere. Only signed-in requests get it: an anonymous hit creates no session,
 * and each login starts with a new token.
 */
class CsrfCookieWebFilter implements WebFilter {

  static final String COOKIE_NAME = "XSRF-TOKEN";

  private static final AuthenticationTrustResolver TRUST = new AuthenticationTrustResolverImpl();

  private final boolean secure;

  /**
   * @param secure the session cookie's {@code Secure} setting, so both cookies follow it even when
   *     TLS ends before the gateway
   */
  CsrfCookieWebFilter(boolean secure) {
    this.secure = secure;
  }

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
    Mono<CsrfToken> token = exchange.getAttribute(CsrfToken.class.getName());
    if (token == null) {
      return chain.filter(exchange);
    }
    return ReactiveSecurityContextHolder.getContext()
        .filter(context -> TRUST.isAuthenticated(context.getAuthentication()))
        .flatMap(signedIn -> token)
        .doOnNext(csrf -> exchange.getResponse().addCookie(cookie(csrf)))
        .then(chain.filter(exchange));
  }

  /** Expires the cookie when the user logs out, with the attributes it was set with. */
  ServerLogoutHandler expireOnLogout() {
    return (exchange, authentication) ->
        Mono.fromRunnable(
            () -> exchange.getExchange().getResponse().addCookie(cookie("").maxAge(0).build()));
  }

  private ResponseCookie cookie(CsrfToken csrf) {
    return cookie(csrf.getToken()).build();
  }

  private ResponseCookie.ResponseCookieBuilder cookie(String value) {
    return ResponseCookie.from(COOKIE_NAME, value)
        .httpOnly(false)
        .secure(secure)
        .sameSite("Lax")
        .path("/");
  }
}
