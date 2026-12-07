package io.github.jaouadioussama.pixora.gateway.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.security.web.server.SecurityWebFilterChain;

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
        .oauth2Login(login ->
            login.authorizationRequestResolver(
                new PromptLoginAuthorizationRequestResolver(registrations)))
        .build();
  }
}
