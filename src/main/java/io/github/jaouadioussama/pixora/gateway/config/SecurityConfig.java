package io.github.jaouadioussama.pixora.gateway.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {

  /**
   * Keeps today's behaviour now that Spring Security is on the classpath: nothing is protected yet
   * because the gateway has no routes. The login chain replaces this one in PIXO-65.
   */
  @Bean
  SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http) {
    return http.authorizeExchange(exchanges -> exchanges.anyExchange().permitAll()).build();
  }
}
