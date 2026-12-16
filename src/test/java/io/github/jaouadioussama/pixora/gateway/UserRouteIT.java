package io.github.jaouadioussama.pixora.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

class UserRouteIT extends AbstractGatewayIT {

  @BeforeEach
  void forgetEarlierRequests() {
    USER_SERVICE.reset();
  }

  @Test
  void shouldRelayTheBearerTokenAndDropTheCookieWhenSignedIn() {
    Login login = logIn();

    webTestClient
        .get()
        .uri("/api/v1/me")
        .cookie("SESSION", login.after().getValue())
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.username")
        .isEqualTo("sara");

    assertThat(USER_SERVICE.requests()).hasSize(1);
    StubService.Request request = USER_SERVICE.requests().getFirst();
    assertThat(request.method()).isEqualTo("GET");
    assertThat(request.uri()).isEqualTo("/v1/users/me");
    assertThat(request.headers().containsHeader(HttpHeaders.COOKIE)).isFalse();
    String authorization = request.headers().getFirst(HttpHeaders.AUTHORIZATION);
    assertThat(authorization).isNotNull().startsWith("Bearer ");
    assertThat(payload(Objects.requireNonNull(authorization)))
        .contains("\"preferred_username\":\"" + USERNAME + "\"");
  }

  @Test
  void shouldKeepTheSubPathAndTheQueryOfMe() {
    Login login = logIn();

    webTestClient
        .get()
        .uri("/api/v1/me/following?limit=5")
        .cookie("SESSION", login.after().getValue())
        .exchange()
        .expectStatus()
        .isOk();

    assertThat(USER_SERVICE.requests())
        .extracting(StubService.Request::uri)
        .containsExactly("/v1/users/me/following?limit=5");
  }

  @Test
  void shouldNotReachTheServiceWhenSignedOut() {
    webTestClient
        .get()
        .uri("/api/v1/me")
        .exchange()
        .expectStatus()
        .isUnauthorized()
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);

    assertThat(USER_SERVICE.requests()).isEmpty();
  }

  @Test
  void shouldRelayTheBearerTokenAndDropTheCookieOnAProfileRead() {
    Login login = logIn();

    webTestClient
        .get()
        .uri("/api/v1/users/sara.k")
        .cookie("SESSION", login.after().getValue())
        .exchange()
        .expectStatus()
        .isOk();

    assertThat(USER_SERVICE.requests()).hasSize(1);
    StubService.Request request = USER_SERVICE.requests().getFirst();
    assertThat(request.method()).isEqualTo("GET");
    assertThat(request.uri()).isEqualTo("/v1/users/sara.k");
    assertThat(request.headers().containsHeader(HttpHeaders.COOKIE)).isFalse();
    assertThat(request.headers().getFirst(HttpHeaders.AUTHORIZATION))
        .isNotNull()
        .startsWith("Bearer ");
  }

  @Test
  void shouldKeepAUsernameWithADotUnderscoreAndCapitalsUnchanged() {
    Login login = logIn();

    webTestClient
        .get()
        .uri("/api/v1/users/Sara.K_1")
        .cookie("SESSION", login.after().getValue())
        .exchange()
        .expectStatus()
        .isOk();

    assertThat(USER_SERVICE.requests())
        .extracting(StubService.Request::uri)
        .containsExactly("/v1/users/Sara.K_1");
  }

  @Test
  void shouldNotReachTheServiceOnAProfileReadWhenSignedOut() {
    webTestClient
        .get()
        .uri("/api/v1/users/sara.k")
        .exchange()
        .expectStatus()
        .isUnauthorized()
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        .expectBody()
        .jsonPath("$.code")
        .isEqualTo("UNAUTHENTICATED");

    assertThat(USER_SERVICE.requests()).isEmpty();
  }

  @Test
  void shouldAnswerNotFoundForMeUnderUsersWithoutReachingTheService() {
    Login login = logIn();

    for (String path : new String[] {"/api/v1/users/me", "/api/v1/users/me/anything"}) {
      webTestClient
          .get()
          .uri(path)
          .cookie("SESSION", login.after().getValue())
          .exchange()
          .expectStatus()
          .isNotFound();
    }

    assertThat(USER_SERVICE.requests()).isEmpty();
  }

  /** The claims of the JWT in an {@code Authorization: Bearer} header, as JSON text. */
  private static String payload(String authorization) {
    String jwt = authorization.substring("Bearer ".length());
    return new String(Base64.getUrlDecoder().decode(jwt.split("\\.")[1]), StandardCharsets.UTF_8);
  }
}
