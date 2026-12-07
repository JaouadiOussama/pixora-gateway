package io.github.jaouadioussama.pixora.gateway.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.server.ServerOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.client.web.server.WebSessionServerOAuth2AuthorizedClientRepository;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.savedrequest.NoOpServerRequestCache;

/** Logs users in with Keycloak: the gateway is the OAuth2 client (authentication.md, section 3). */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {

  @Bean
  SecurityWebFilterChain securityWebFilterChain(
      ServerHttpSecurity http, ReactiveClientRegistrationRepository registrations) {
    return http.authorizeExchange(exchanges ->
            exchanges
                .pathMatchers("/actuator/health", "/actuator/health/**")
                .permitAll()
                .anyExchange()
                .authenticated())
        // After login the user always lands on "/": returning to the first page asked is out of
        // scope.
        .requestCache(cache -> cache.requestCache(NoOpServerRequestCache.getInstance()))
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
