package io.github.jaouadioussama.pixora.gateway.config;

import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.security.web.server.csrf.CsrfToken;
import org.springframework.security.web.server.csrf.DefaultCsrfToken;
import org.springframework.security.web.server.csrf.ServerCsrfTokenRepository;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Keeps the CSRF token in the Redis session, so the check compares the header with a value the
 * gateway holds (authentication.md, section 9). Spring's {@code
 * WebSessionServerCsrfTokenRepository} also changes the session id when it saves a token, which
 * signs out every other tab or parallel request still sending the old cookie; the id already
 * changes at login, so this one keeps it.
 */
final class SessionCsrfTokenRepository implements ServerCsrfTokenRepository {

  static final String HEADER_NAME = "X-XSRF-TOKEN";
  private static final String PARAMETER_NAME = "_csrf";
  private static final String ATTRIBUTE = SessionCsrfTokenRepository.class.getName() + ".TOKEN";

  @Override
  public Mono<CsrfToken> generateToken(ServerWebExchange exchange) {
    return Mono.fromCallable(() -> token(UUID.randomUUID().toString()));
  }

  @Override
  public Mono<Void> saveToken(ServerWebExchange exchange, @Nullable CsrfToken token) {
    return exchange
        .getSession()
        .doOnNext(session -> {
          if (token == null) {
            session.getAttributes().remove(ATTRIBUTE);
          } else {
            session.getAttributes().put(ATTRIBUTE, token.getToken());
          }
        })
        .then();
  }

  @Override
  public Mono<CsrfToken> loadToken(ServerWebExchange exchange) {
    return exchange
        .getSession()
        .mapNotNull(session -> session.<String>getAttribute(ATTRIBUTE))
        .map(SessionCsrfTokenRepository::token);
  }

  private static CsrfToken token(String value) {
    return new DefaultCsrfToken(HEADER_NAME, PARAMETER_NAME, value);
  }
}
