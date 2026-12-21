package io.github.jaouadioussama.pixora.gateway.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.session.MapSession;
import org.springframework.session.ReactiveSessionRepository;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class TolerantSessionRepositoryTest {

  private final MapSession session = new MapSession();

  @SuppressWarnings("unchecked")
  private final ReactiveSessionRepository<MapSession> delegate =
      mock(ReactiveSessionRepository.class);

  private final ReactiveSessionRepository<MapSession> repository =
      new TolerantSessionRepository<>(delegate);

  @Test
  void shouldCompleteWhenTheSessionWasInvalidatedMeanwhile() {
    when(delegate.save(session))
        .thenReturn(Mono.error(new IllegalStateException("Session was invalidated")));

    StepVerifier.create(repository.save(session)).verifyComplete();
  }

  @Test
  void shouldStillFailOnOtherSaveErrors() {
    when(delegate.save(session)).thenReturn(Mono.error(new IllegalStateException("Redis is down")));

    StepVerifier.create(repository.save(session))
        .expectErrorSatisfies(error ->
            assertThat(error).isInstanceOf(IllegalStateException.class).hasMessage("Redis is down"))
        .verify();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "creationTime key must not be null",
        "lastAccessedTime key must not be null",
        "maxInactiveInterval key must not be null"
      })
  void shouldAnswerNoSessionAndDeleteItWhenTheSessionLacksABaseField(String message) {
    when(delegate.findById("id")).thenReturn(Mono.error(new IllegalStateException(message)));
    when(delegate.deleteById("id")).thenReturn(Mono.empty());

    StepVerifier.create(repository.findById("id")).verifyComplete();
    verify(delegate).deleteById("id");
  }

  @Test
  void shouldStillFailOnOtherLoadErrors() {
    when(delegate.findById("id"))
        .thenReturn(Mono.error(new IllegalStateException("Redis is down")));
    when(delegate.findById("other")).thenReturn(Mono.error(new IllegalArgumentException("bad")));
    when(delegate.findById("no-message")).thenReturn(Mono.error(new IllegalStateException()));

    StepVerifier.create(repository.findById("id"))
        .expectError(IllegalStateException.class)
        .verify();
    StepVerifier.create(repository.findById("other"))
        .expectError(IllegalArgumentException.class)
        .verify();
    StepVerifier.create(repository.findById("no-message"))
        .expectErrorSatisfies(
            error -> assertThat(error).isExactlyInstanceOf(IllegalStateException.class))
        .verify();
    verify(delegate, never()).deleteById(anyString());
  }

  @Test
  void shouldPassTheOtherCallsThrough() {
    when(delegate.findById("id")).thenReturn(Mono.just(session));
    when(delegate.deleteById("id")).thenReturn(Mono.empty());

    StepVerifier.create(repository.findById("id")).expectNext(session).verifyComplete();
    StepVerifier.create(repository.deleteById("id")).verifyComplete();
  }
}
