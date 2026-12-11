package io.github.jaouadioussama.pixora.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.util.UriComponentsBuilder;

class LogoutIT extends AbstractGatewayIT {

  @Test
  void shouldRedirectToKeycloakAndDeleteTheSessionOnPostWithCsrfToken() {
    Login login = logIn();
    String session = login.after().getValue();

    EntityExchangeResult<Void> result = logOut(session, csrfToken(login));

    URI endSession = location(result);
    assertThat(endSession.toString()).startsWith(keycloakUrl("/realms/pixora/protocol/"));
    assertThat(endSession.getPath()).endsWith("/logout");
    var query = UriComponentsBuilder.fromUri(endSession).build().getQueryParams();
    assertThat(query.getFirst("id_token_hint")).isNotBlank();
    assertThat(query.getFirst("post_logout_redirect_uri")).endsWith("/welcome");
    assertThat(sessionExists(session)).isFalse();
    assertThat(sessionCookie(result).getMaxAge()).isEqualTo(Duration.ZERO);
    assertThat(result.getResponseCookies().get("XSRF-TOKEN"))
        .singleElement()
        .satisfies(cookie -> {
          assertThat(cookie.getMaxAge()).isEqualTo(Duration.ZERO);
          assertThat(cookie.getPath()).isEqualTo("/");
        });
  }

  @Test
  void shouldAcceptTheCsrfTokenInTheFormField() {
    Login login = logIn();

    EntityExchangeResult<Void> result = logOut(login.after().getValue(), csrfToken(login));

    assertThat(location(result).getPath()).endsWith("/logout");
  }

  @Test
  void shouldAnswer401WithTheOldSessionCookieAfterLogout() {
    Login login = logIn();
    String session = login.after().getValue();
    logOut(session, csrfToken(login));

    webTestClient
        .get()
        .uri("/api/v1/me")
        .cookie("SESSION", session)
        .exchange()
        .expectStatus()
        .isUnauthorized()
        .expectHeader()
        .doesNotExist("Location");
  }

  @Test
  void shouldSendNoStoreOnApiResponses() {
    Login login = logIn();
    String session = login.after().getValue();

    webTestClient
        .get()
        .uri("/api/v1/me")
        .cookie("SESSION", session)
        .exchange()
        .expectStatus()
        .isOk()
        .expectHeader()
        .valueMatches("Cache-Control", ".*no-store.*");
    logOut(session, csrfToken(login));
    webTestClient
        .get()
        .uri("/api/v1/me")
        .cookie("SESSION", session)
        .exchange()
        .expectHeader()
        .valueMatches("Cache-Control", ".*no-store.*");
  }

  @Test
  void shouldShowTheLoginFormAfterFollowingTheEndSessionRedirect() {
    Login login = logIn();
    URI endSession = location(logOut(login.after().getValue(), csrfToken(login)));

    URI back = login.browser().endSession(endSession);
    String page = login.browser().open(location(start("/oauth2/authorization/keycloak")));

    assertThat(back.getPath()).isEqualTo("/welcome");
    assertThat(page).contains("kc-form-login");
  }

  @Test
  void shouldRejectPostWithoutCsrfTokenAndKeepTheSession() {
    Login login = logIn();
    String session = login.after().getValue();
    // Puts a CSRF token in the session, so the 403 comes from the missing token in the request and
    // not from an empty session.
    csrfToken(login);

    webTestClient
        .post()
        .uri("/logout")
        .cookie("SESSION", session)
        .exchange()
        .expectStatus()
        .isForbidden();

    assertThat(sessionExists(session)).isTrue();
  }

  @Test
  void shouldNotLogOutOnGet() {
    Login login = logIn();
    String session = login.after().getValue();

    webTestClient.get().uri("/logout").cookie("SESSION", session).exchange();

    assertThat(sessionExists(session)).isTrue();
  }

  @Test
  void shouldRedirectToWelcomeWhenThereIsNoSession() {
    for (String cookie : new String[] {null, "expired-or-unknown-session"}) {
      var request = webTestClient.post().uri("/logout");
      if (cookie != null) {
        request.cookie("SESSION", cookie);
      }
      EntityExchangeResult<Void> result =
          request.exchange().expectStatus().isFound().expectBody().isEmpty();

      assertThat(location(result).getPath()).isEqualTo("/welcome");
    }
  }

  /** The form POST the app sends: the token travels in the {@code _csrf} field. */
  private EntityExchangeResult<Void> logOut(String session, String csrfToken) {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("_csrf", csrfToken);
    return webTestClient
        .post()
        .uri("/logout")
        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
        .cookie("SESSION", session)
        .cookie("XSRF-TOKEN", csrfToken)
        .bodyValue(form)
        .exchange()
        .expectStatus()
        .isFound()
        .expectBody()
        .isEmpty();
  }

  private boolean sessionExists(String session) {
    try {
      return !REDIS
          .execInContainer("redis-cli", "EXISTS", "pixora:gateway:session:sessions:" + session)
          .getStdout()
          .trim()
          .equals("0");
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
