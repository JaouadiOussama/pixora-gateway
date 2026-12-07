package io.github.jaouadioussama.pixora.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LoginIT extends AbstractGatewayIT {

  @Test
  void shouldCreateSessionAndRedirectToStartPageAfterCodeFlow() {
    Login login = logIn();

    assertThat(login.redirect().getPath()).isEqualTo("/");
    assertThat(login.after().getValue()).isNotEqualTo(login.before().getValue());
    assertThat(login.after().getMaxAge().isNegative()).isTrue();
  }

  @Test
  void shouldRedirectToStartPageEvenWhenAnotherPageWasAskedFirst() {
    Login login = logIn("/somewhere");

    assertThat(login.redirect().getPath()).isEqualTo("/");
  }

  @Test
  void shouldKeepWorkingWithTheSameSessionCookie() {
    Login login = logIn();

    for (int tab = 0; tab < 2; tab++) {
      // No route matches yet, so a signed-in request is a 404; a signed-out one is a redirect.
      webTestClient
          .get()
          .uri("/somewhere")
          .cookie("SESSION", login.after().getValue())
          .exchange()
          .expectStatus()
          .isNotFound();
    }
  }

  @Test
  void shouldStoreTheSessionUnderTheGatewayKeyPrefix() throws Exception {
    Login login = logIn();

    String keys =
        REDIS
            .execInContainer("redis-cli", "--scan", "--pattern", "pixora:gateway:session:*")
            .getStdout();

    assertThat(keys).contains(login.after().getValue());
  }

  @Test
  void shouldKeepTheTokensInTheRedisSession() throws Exception {
    Login login = logIn();

    String fields =
        REDIS
            .execInContainer(
                "redis-cli", "HKEYS", "pixora:gateway:session:sessions:" + login.after().getValue())
            .getStdout();

    assertThat(fields)
        .contains(
            "sessionAttr:org.springframework.security.oauth2.client.web.server."
                + "WebSessionServerOAuth2AuthorizedClientRepository.AUTHORIZED_CLIENTS");
  }

  @Test
  void shouldRedirectToKeycloakWhenThereIsNoSession() {
    webTestClient
        .get()
        .uri("/somewhere")
        .exchange()
        .expectStatus()
        .isFound()
        .expectHeader()
        .value(
            "Location",
            location -> assertThat(location).endsWith("/oauth2/authorization/keycloak"));
  }
}
