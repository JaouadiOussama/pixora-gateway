package io.github.jaouadioussama.pixora.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class ApiSecurityIT extends AbstractGatewayIT {

  private static final String CSRF_PROBLEM_TYPE =
      "https://github.com/JaouadiOussama/pixora/blob/main/contracts/problem-types.md#csrf-token-invalid";

  @Test
  void shouldAnswer401ProblemJsonWithoutSession() {
    webTestClient
        .get()
        .uri("/api/v1/me")
        .accept(MediaType.TEXT_HTML)
        .exchange()
        .expectStatus()
        .isUnauthorized()
        .expectHeader()
        .doesNotExist("Location")
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        .expectBody()
        .jsonPath("$.type")
        .isEqualTo("about:blank")
        .jsonPath("$.title")
        .isEqualTo("Unauthorized")
        .jsonPath("$.status")
        .isEqualTo(401)
        .jsonPath("$.instance")
        .isEqualTo("/api/v1/me")
        .jsonPath("$.code")
        .isEqualTo("UNAUTHENTICATED");
  }

  @Test
  void shouldRejectPostWithoutCsrfToken() {
    Login login = logIn();

    webTestClient
        .post()
        .uri("/api/v1/posts")
        .cookie("SESSION", login.after().getValue())
        .exchange()
        .expectStatus()
        .isForbidden()
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        .expectBody()
        .jsonPath("$.type")
        .isEqualTo(CSRF_PROBLEM_TYPE)
        .jsonPath("$.title")
        .isEqualTo("CSRF token missing or invalid")
        .jsonPath("$.status")
        .isEqualTo(403)
        .jsonPath("$.instance")
        .isEqualTo("/api/v1/posts")
        .jsonPath("$.code")
        .isEqualTo("CSRF_TOKEN_INVALID");
  }

  @Test
  void shouldRejectPostWithAPlantedCsrfCookie() {
    Login login = logIn();
    csrfToken(login);

    // The token lives in the session: a cookie and header that only match each other are refused.
    webTestClient
        .post()
        .uri("/api/v1/posts")
        .cookie("SESSION", login.after().getValue())
        .cookie("XSRF-TOKEN", "planted")
        .header("X-XSRF-TOKEN", "planted")
        .exchange()
        .expectStatus()
        .isForbidden()
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        .expectBody()
        .jsonPath("$.code")
        .isEqualTo("CSRF_TOKEN_INVALID");
  }

  @Test
  void shouldAcceptPostWithCsrfToken() {
    Login login = logIn();
    String token = csrfToken(login);

    // No route matches /api/v1/posts yet: passing the CSRF check ends in a 404.
    webTestClient
        .post()
        .uri("/api/v1/posts")
        .cookie("SESSION", login.after().getValue())
        .cookie("XSRF-TOKEN", token)
        .header("X-XSRF-TOKEN", token)
        .exchange()
        .expectStatus()
        .isNotFound();
  }

  @Test
  void shouldSetReadableXsrfTokenCookie() {
    var cookie = csrfCookie(logIn());

    assertThat(cookie.isHttpOnly()).isFalse();
    assertThat(cookie.getPath()).isEqualTo("/");
    assertThat(cookie.isSecure()).isTrue();
    assertThat(cookie.getSameSite()).isEqualTo("Lax");
    assertThat(cookie.getValue()).isNotBlank();
  }

  @Test
  void shouldAnswer401AndClearSessionWhenRefreshFails() throws Exception {
    Login login = logIn();
    String session = login.after().getValue();
    // The access token lives 5 seconds in the test realm, shorter than the refresh margin, so
    // every API call asks Keycloak for a new one.
    endKeycloakSessions();

    webTestClient
        .get()
        .uri("/api/v1/me")
        .cookie("SESSION", session)
        .exchange()
        .expectStatus()
        .isUnauthorized()
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        .expectCookie()
        .maxAge("SESSION", Duration.ZERO);

    assertThat(
            REDIS
                .execInContainer(
                    "redis-cli", "EXISTS", "pixora:gateway:session:sessions:" + session)
                .getStdout()
                .trim())
        .isEqualTo("0");
  }
}
