package io.github.jaouadioussama.pixora.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * A request can still carry a session id that is gone, typically one sent before the login changed
 * it. Its answer may arrive after the login's, so it must leave the {@code SESSION} cookie alone.
 */
class UnknownSessionCookieIT extends AbstractGatewayIT {

  @Test
  void shouldKeepTheCookieOnAStaticRequestWithThePreLoginId() {
    Login login = logIn();

    webTestClient
        .get()
        .uri("/main-kwcPOsAU.js")
        .cookie("SESSION", login.before().getValue())
        .exchange()
        .expectStatus()
        .isOk()
        .expectCookie()
        .doesNotExist("SESSION");

    webTestClient
        .get()
        .uri("/api/v1/me")
        .cookie("SESSION", login.after().getValue())
        .exchange()
        .expectStatus()
        .isOk();
  }

  @Test
  void shouldAnswer401WithoutTouchingTheCookieForAnUnknownId() {
    webTestClient
        .get()
        .uri("/api/v1/me")
        .cookie("SESSION", UUID.randomUUID().toString())
        .exchange()
        .expectStatus()
        .isUnauthorized()
        .expectCookie()
        .doesNotExist("SESSION");
  }

  @Test
  void shouldNeverAdoptAnUnknownId() throws Exception {
    String unknown = UUID.randomUUID().toString();
    for (String path : new String[] {"/", "/api/v1/me"}) {
      webTestClient.get().uri(path).cookie("SESSION", unknown).exchange();
    }

    String started =
        sessionCookie(
                webTestClient
                    .get()
                    .uri("/oauth2/authorization/keycloak")
                    .cookie("SESSION", unknown)
                    .exchange()
                    .expectStatus()
                    .isFound()
                    .expectBody()
                    .isEmpty())
            .getValue();

    assertThat(started).isNotEqualTo(unknown);
    assertThat(
            REDIS
                .execInContainer(
                    "redis-cli", "EXISTS", "pixora:gateway:session:sessions:" + unknown)
                .getStdout()
                .trim())
        .isEqualTo("0");
  }
}
