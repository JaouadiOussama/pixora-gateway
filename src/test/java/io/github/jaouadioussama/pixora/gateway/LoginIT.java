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
  void shouldNotAskForRegistrationOnPlainLogin() {
    var start = start("/oauth2/authorization/keycloak");

    assertThat(location(start).getQuery()).contains("prompt=login").doesNotContain("prompt=create");
  }

  @Test
  void shouldKeepWorkingWithTheSameSessionCookie() {
    Login login = logIn();

    for (int tab = 0; tab < 2; tab++) {
      webTestClient
          .get()
          .uri("/api/v1/me")
          .cookie("SESSION", login.after().getValue())
          .exchange()
          .expectStatus()
          .isOk();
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
}
