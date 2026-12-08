package io.github.jaouadioussama.pixora.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

class WebRouteIT extends AbstractGatewayIT {

  @BeforeEach
  void forgetEarlierRequests() {
    WEB.reset();
  }

  @Test
  void shouldServeTheAppToASignedOutVisitor() {
    for (String path : new String[] {"/", "/some/app/page"}) {
      webTestClient
          .get()
          .uri(path)
          .accept(MediaType.TEXT_HTML)
          .cookie("SESSION", "not-a-session")
          .exchange()
          .expectStatus()
          .isOk();
    }

    assertThat(WEB.requests())
        .extracting(StubService.Request::uri)
        .containsExactly("/", "/some/app/page");
    assertThat(WEB.requests())
        .allSatisfy(request -> {
          assertThat(request.headers().containsHeader(HttpHeaders.COOKIE)).isFalse();
          assertThat(request.headers().containsHeader(HttpHeaders.AUTHORIZATION)).isFalse();
        });
  }

  @Test
  void shouldNotStartASessionForAnAnonymousVisitor() {
    webTestClient
        .get()
        .uri("/")
        .accept(MediaType.TEXT_HTML)
        .exchange()
        .expectStatus()
        .isOk()
        .expectCookie()
        .doesNotExist("SESSION")
        .expectCookie()
        .doesNotExist("XSRF-TOKEN");
  }

  @Test
  void shouldNotSendUnknownApiOrGatewayPathsToTheApp() {
    Login login = logIn();
    WEB.reset();

    for (String path :
        new String[] {
          "/api/v1/unknown", "/oauth2/unknown", "/login/unknown", "/actuator/unknown"
        }) {
      webTestClient
          .get()
          .uri(path)
          .cookie("SESSION", login.after().getValue())
          .exchange()
          .expectStatus()
          .isNotFound();
    }

    assertThat(WEB.requests()).isEmpty();
  }
}
