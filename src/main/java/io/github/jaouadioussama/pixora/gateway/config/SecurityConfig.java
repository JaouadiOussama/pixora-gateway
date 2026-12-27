package io.github.jaouadioussama.pixora.gateway.config;

import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.client.ReactiveOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.oidc.web.server.logout.OidcClientInitiatedServerLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.server.ServerOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.client.web.server.WebSessionServerOAuth2AuthorizedClientRepository;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.authentication.logout.DelegatingServerLogoutHandler;
import org.springframework.security.web.server.authentication.logout.SecurityContextServerLogoutHandler;
import org.springframework.security.web.server.authentication.logout.ServerLogoutSuccessHandler;
import org.springframework.security.web.server.authentication.logout.WebSessionServerLogoutHandler;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.security.web.server.context.ServerSecurityContextRepository;
import org.springframework.security.web.server.context.WebSessionServerSecurityContextRepository;
import org.springframework.security.web.server.csrf.CsrfWebFilter;
import org.springframework.security.web.server.savedrequest.NoOpServerRequestCache;
import org.springframework.security.web.server.util.matcher.AndServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.NegatedServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher.MatchResult;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;
import org.springframework.web.server.WebSession;
import tools.jackson.databind.json.JsonMapper;

/** Logs users in with Keycloak: the gateway is the OAuth2 client (authentication.md, section 3). */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {

  @Bean
  SecurityWebFilterChain securityWebFilterChain(
      ServerHttpSecurity http,
      ReactiveClientRegistrationRepository registrations,
      ReactiveOAuth2AuthorizedClientManager clients,
      JsonMapper jsonMapper,
      @Value("${server.reactive.session.cookie.secure:true}") boolean secureCookies) {
    ProblemJsonResponses problems = new ProblemJsonResponses(jsonMapper);
    CsrfCookieWebFilter csrfCookie = new CsrfCookieWebFilter(secureCookies);
    return http.authorizeExchange(exchanges ->
            exchanges
                .pathMatchers("/actuator/health", "/actuator/health/**")
                .permitAll()
                // Photos are for signed-in users only (media.md, section 7).
                .pathMatchers("/api/**", "/media/**")
                .authenticated()
                // The rest is the Angular app: its welcome page is public and its guard protects
                // the private pages, which only show what the API gives a signed-in user.
                .anyExchange()
                .permitAll())
        // After login the user always lands on "/": returning to the first page asked is out of
        // scope.
        .requestCache(cache -> cache.requestCache(NoOpServerRequestCache.getInstance()))
        // /api/** and /media/** need a session and never redirect to the login page: Angular reacts
        // to a 401 (authentication.md, section 4).
        .exceptionHandling(handling ->
            handling.authenticationEntryPoint(
                (exchange, failure) -> problems.unauthenticated(exchange)))
        .csrf(csrf ->
            csrf.requireCsrfProtectionMatcher(csrfProtectedRequests())
                .csrfTokenRepository(new SessionCsrfTokenRepository())
                .csrfTokenRequestHandler(new HeaderCsrfTokenRequestHandler())
                .accessDeniedHandler(csrfRefusal(problems)))
        .addFilterAfter(
            new ApiSessionRefreshFilter(clients, problems), SecurityWebFiltersOrder.AUTHORIZATION)
        // Last, so only a signed-in request that passed every check gets the cookie.
        .addFilterAt(csrfCookie, SecurityWebFiltersOrder.LAST)
        .logout(logout ->
            logout
                .requiresLogout(ServerWebExchangeMatchers.pathMatchers(HttpMethod.POST, "/logout"))
                // The session goes last: clearing the security context after it would start a new
                // session and send the browser a fresh SESSION cookie. The CSRF cookie goes too
                // (login-and-sign-up.md, section 3.5).
                .logoutHandler(
                    new DelegatingServerLogoutHandler(
                        new SecurityContextServerLogoutHandler(),
                        new WebSessionServerLogoutHandler(),
                        csrfCookie.expireOnLogout()))
                .logoutSuccessHandler(logoutSuccessHandler(registrations)))
        .oauth2Login(login ->
            login.authorizationRequestResolver(
                new PixoraAuthorizationRequestResolver(registrations)))
        .build();
  }

  /**
   * Every state-changing request needs the CSRF token, except a logout that carries no live
   * session: there is no token to compare and nothing to protect, and the user should still land on
   * the welcome page, not on an error (authentication.md, section 8).
   */
  private static ServerWebExchangeMatcher csrfProtectedRequests() {
    ServerWebExchangeMatcher logout =
        ServerWebExchangeMatchers.pathMatchers(HttpMethod.POST, "/logout");
    ServerWebExchangeMatcher withoutSession =
        exchange ->
            exchange
                .getSession()
                .map(WebSession::isStarted)
                .flatMap(started -> started ? MatchResult.notMatch() : MatchResult.match());
    return new AndServerWebExchangeMatcher(
        CsrfWebFilter.DEFAULT_CSRF_MATCHER,
        new NegatedServerWebExchangeMatcher(
            new AndServerWebExchangeMatcher(logout, withoutSession)));
  }

  /**
   * The CSRF check runs before the login is read, so an ended session, which has no token to
   * compare, fails it first. A refused write on {@code /api/**} with nobody signed in is answered
   * {@code 401}: the session check comes first (contracts/openapi/user-service.yaml), and the app
   * starts the login on it.
   */
  private static ServerAccessDeniedHandler csrfRefusal(ProblemJsonResponses problems) {
    ServerSecurityContextRepository logins = new WebSessionServerSecurityContextRepository();
    return (exchange, denied) -> {
      if (!exchange.getRequest().getPath().value().startsWith("/api/")) {
        return problems.csrfTokenInvalid(exchange);
      }
      return logins
          .load(exchange)
          .hasElement()
          .flatMap(signedIn ->
              signedIn ? problems.csrfTokenInvalid(exchange) : problems.unauthenticated(exchange));
    };
  }

  /**
   * Ends the Keycloak session too and brings the user back to the welcome page, the only
   * post-logout URI the realm allows (authentication.md, section 8). With no session there is no
   * Keycloak session to end: the user goes straight to the welcome page.
   */
  private static ServerLogoutSuccessHandler logoutSuccessHandler(
      ReactiveClientRegistrationRepository registrations) {
    OidcClientInitiatedServerLogoutSuccessHandler handler =
        new OidcClientInitiatedServerLogoutSuccessHandler(registrations);
    handler.setPostLogoutRedirectUri("{baseUrl}/welcome");
    handler.setLogoutSuccessUrl(URI.create("/welcome"));
    return handler;
  }

  /** At most 32 KB for the body of every routed request (authentication.md, section 9). */
  @Bean
  RequestBodyLimitFilter requestBodyLimitFilter(JsonMapper jsonMapper) {
    return new RequestBodyLimitFilter(new ProblemJsonResponses(jsonMapper));
  }

  /**
   * Keeps the user's tokens in the Redis session, so they end with it (authentication.md, section
   * 3). Boot's default keeps them in the gateway's memory.
   */
  @Bean
  ServerOAuth2AuthorizedClientRepository authorizedClientRepository() {
    return new WebSessionServerOAuth2AuthorizedClientRepository();
  }
}
