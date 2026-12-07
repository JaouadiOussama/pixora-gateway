package io.github.jaouadioussama.pixora.gateway.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.mock.web.server.MockWebSession;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.oauth2.client.ClientAuthorizationException;
import org.springframework.security.oauth2.client.ClientAuthorizationRequiredException;
import org.springframework.security.oauth2.client.ReactiveOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.json.JsonMapper;

class ApiSessionRefreshFilterTest {

  private final ReactiveOAuth2AuthorizedClientManager clients =
      mock(ReactiveOAuth2AuthorizedClientManager.class);
  private final ApiSessionRefreshFilter filter =
      new ApiSessionRefreshFilter(clients, new ProblemJsonResponses(JsonMapper.builder().build()));
  private final MockWebSession session = new MockWebSession();
  private final MockServerWebExchange exchange =
      MockServerWebExchange.builder(MockServerHttpRequest.get("/api/v1/me"))
          .session(session)
          .build();
  private final AtomicBoolean chainCalled = new AtomicBoolean();

  @BeforeEach
  void startSession() {
    session.start();
  }

  @Test
  void shouldEndTheSessionAndAnswer401WhenKeycloakAnswersInvalidGrant() {
    failRefreshWith(rejected(OAuth2ErrorCodes.INVALID_GRANT));

    run();

    assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(session.isStarted()).isFalse();
    assertThat(chainCalled).isFalse();
  }

  @Test
  void shouldEndTheSessionAndAnswer401WhenTheSessionHasNoAuthorizedClient() {
    failRefreshWith(new ClientAuthorizationRequiredException("keycloak"));

    run();

    assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(session.isStarted()).isFalse();
    assertThat(chainCalled).isFalse();
  }

  @Test
  void shouldKeepTheSessionAndAnswer503WhenKeycloakIsUnavailable() {
    failRefreshWith(rejected(OAuth2ErrorCodes.SERVER_ERROR));

    run();

    assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    StepVerifier.create(exchange.getResponse().getBodyAsString())
        .assertNext(body -> assertThat(body).contains("\"code\":\"SERVICE_UNAVAILABLE\""))
        .verifyComplete();
    assertThat(session.isStarted()).isTrue();
    assertThat(chainCalled).isFalse();
  }

  @Test
  void shouldKeepTheSessionAndAnswer503WhenTheTokenEndpointCannotBeReached() {
    failRefreshWith(new IllegalStateException("connection refused"));

    run();

    assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    assertThat(session.isStarted()).isTrue();
    assertThat(chainCalled).isFalse();
  }

  private void failRefreshWith(Throwable error) {
    when(clients.authorize(any())).thenReturn(Mono.error(error));
  }

  private static ClientAuthorizationException rejected(String code) {
    return new ClientAuthorizationException(new OAuth2Error(code), "keycloak");
  }

  private void run() {
    StepVerifier.create(
            filter
                .filter(
                    exchange,
                    ignored -> {
                      chainCalled.set(true);
                      return Mono.empty();
                    })
                .contextWrite(
                    ReactiveSecurityContextHolder.withAuthentication(
                        new TestingAuthenticationToken("sara", "n/a"))))
        .verifyComplete();
  }
}
