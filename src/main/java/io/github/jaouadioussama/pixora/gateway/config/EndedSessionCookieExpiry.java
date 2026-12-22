package io.github.jaouadioussama.pixora.gateway.config;

import java.util.List;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebSession;
import org.springframework.web.server.session.WebSessionIdResolver;
import org.springframework.web.server.session.WebSessionManager;

/**
 * Expires the {@code SESSION} cookie only when this request ended its session. Spring also expires
 * it when the request's session id is not found, but the cookie is removed by name: a late request
 * sent with the pre-login id would remove the cookie the login has just set.
 */
final class EndedSessionCookieExpiry implements BeanPostProcessor {

  private static final String SESSION_ATTRIBUTE =
      EndedSessionCookieExpiry.class.getName() + ".SESSION";

  @Override
  public Object postProcessAfterInitialization(Object bean, String beanName) {
    if (bean instanceof WebSessionManager manager) {
      return rememberingTheSession(manager);
    }
    if (bean instanceof WebSessionIdResolver resolver) {
      return expiringOnlyEndedSessions(resolver);
    }
    return bean;
  }

  private static WebSessionManager rememberingTheSession(WebSessionManager manager) {
    return exchange ->
        manager
            .getSession(exchange)
            .doOnNext(session -> exchange.getAttributes().put(SESSION_ATTRIBUTE, session));
  }

  private static WebSessionIdResolver expiringOnlyEndedSessions(WebSessionIdResolver resolver) {
    return new WebSessionIdResolver() {
      @Override
      public List<String> resolveSessionIds(ServerWebExchange exchange) {
        return resolver.resolveSessionIds(exchange);
      }

      @Override
      public void setSessionId(ServerWebExchange exchange, String sessionId) {
        resolver.setSessionId(exchange, sessionId);
      }

      @Override
      public void expireSession(ServerWebExchange exchange) {
        // A session that was not found is replaced by a new one, which is not expired.
        WebSession session = exchange.getAttribute(SESSION_ATTRIBUTE);
        if (session != null && session.isExpired()) {
          resolver.expireSession(exchange);
        }
      }
    };
  }
}
