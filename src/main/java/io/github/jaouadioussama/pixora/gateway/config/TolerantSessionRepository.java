package io.github.jaouadioussama.pixora.gateway.config;

import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.session.ReactiveSessionRepository;
import org.springframework.session.Session;
import reactor.core.publisher.Mono;

/**
 * Lets a request finish when another request ended its session meanwhile, by a logout or by the
 * session id change at login. Every request that loaded the session saves it when its response
 * commits, and Spring Session's Redis repository fails that save with {@code Session was
 * invalidated} once the key is gone, which turned the response into a {@code 500}. The session is
 * over, so there is nothing left to save (authentication.md, section 8).
 *
 * <p>The same race breaks the load: a request that reads the session hash while the logout deletes
 * it, or after a late write left only some fields, makes the mapper fail with a missing key. A
 * session without its base fields is not a session, so the request is answered as if it had none
 * and the broken hash is deleted, so it fails no later request.
 */
final class TolerantSessionRepository<S extends Session> implements ReactiveSessionRepository<S> {

  private static final Logger log = LoggerFactory.getLogger(TolerantSessionRepository.class);

  // Spring Session has no dedicated exception for this case.
  private static final String SESSION_ENDED = "Session was invalidated";

  // Spring Session's RedisSessionMapper fails with "<key> key must not be null" for these fields.
  private static final Set<String> MISSING_KEY =
      Set.of(
          "creationTime key must not be null",
          "lastAccessedTime key must not be null",
          "maxInactiveInterval key must not be null");

  private final ReactiveSessionRepository<S> delegate;

  TolerantSessionRepository(ReactiveSessionRepository<S> delegate) {
    this.delegate = delegate;
  }

  @Override
  public Mono<S> createSession() {
    return delegate.createSession();
  }

  @Override
  public Mono<Void> save(S session) {
    return delegate
        .save(session)
        .onErrorResume(
            error ->
                error instanceof IllegalStateException && SESSION_ENDED.equals(error.getMessage()),
            error -> {
              log.debug("Session ended before the response, nothing to save");
              return Mono.empty();
            });
  }

  @Override
  public Mono<S> findById(String id) {
    return delegate
        .findById(id)
        .onErrorResume(
            error ->
                error instanceof IllegalStateException
                    && error.getMessage() != null
                    && MISSING_KEY.contains(error.getMessage()),
            error -> {
              log.debug("Session partly gone, answering as without a session");
              return delegate.deleteById(id).then(Mono.empty());
            });
  }

  @Override
  public Mono<Void> deleteById(String id) {
    return delegate.deleteById(id);
  }
}
