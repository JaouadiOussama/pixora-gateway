package io.github.jaouadioussama.pixora.gateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.client.ReactiveOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.server.ServerOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.client.web.server.WebSessionServerOAuth2AuthorizedClientRepository;
import org.springframework.security.web.server.DelegatingServerAuthenticationEntryPoint;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.authentication.RedirectServerAuthenticationEntryPoint;
import org.springframework.security.web.server.csrf.ServerCsrfTokenRequestAttributeHandler;
import org.springframework.security.web.server.savedrequest.NoOpServerRequestCache;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;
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
    // /api/** never redirects to the login page: Angular reacts to a 401 (authentication.md,
    // section 3).
    DelegatingServerAuthenticationEntryPoint entryPoint =
        new DelegatingServerAuthenticationEntryPoint(
            new DelegatingServerAuthenticationEntryPoint.DelegateEntry(
                ServerWebExchangeMatchers.pathMatchers("/api/**"),
                (exchange, failure) -> problems.unauthenticated(exchange)));
    entryPoint.setDefaultEntryPoint(
        new RedirectServerAuthenticationEntryPoint("/oauth2/authorization/keycloak"));
    return http.authorizeExchange(exchanges ->
            exchanges
                .pathMatchers("/actuator/health", "/actuator/health/**")
                .permitAll()
                .pathMatchers("/api/**")
                .authenticated()
                // The rest is the Angular app: its welcome page is public and its guard protects
                // the private pages, which only show what the API gives a signed-in user.
                .anyExchange()
                .permitAll())
        // After login the user always lands on "/": returning to the first page asked is out of
        // scope.
        .requestCache(cache -> cache.requestCache(NoOpServerRequestCache.getInstance()))
        .exceptionHandling(handling -> handling.authenticationEntryPoint(entryPoint))
        .csrf(csrf ->
            csrf.csrfTokenRepository(new SessionCsrfTokenRepository())
                .csrfTokenRequestHandler(new ServerCsrfTokenRequestAttributeHandler()))
        .addFilterAfter(
            new ApiSessionRefreshFilter(clients, problems), SecurityWebFiltersOrder.AUTHORIZATION)
        // Last, so only a signed-in request that passed every check gets the cookie.
        .addFilterAt(new CsrfCookieWebFilter(secureCookies), SecurityWebFiltersOrder.LAST)
        .oauth2Login(login ->
            login.authorizationRequestResolver(
                new PromptLoginAuthorizationRequestResolver(registrations)))
        .build();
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
