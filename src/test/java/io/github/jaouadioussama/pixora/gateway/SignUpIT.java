package io.github.jaouadioussama.pixora.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseCookie;

class SignUpIT extends AbstractGatewayIT {

  private static final String ENTRY = "/oauth2/signup/keycloak";

  @Test
  void shouldRedirectToKeycloakWithPkceAndStateWithoutASession() {
    var start = start(ENTRY);

    URI authorizationUri = location(start);
    assertThat(authorizationUri.toString())
        .startsWith(keycloakUrl("/realms/pixora/protocol/openid-connect/auth"));
    assertThat(authorizationUri.getQuery())
        .contains("client_id=pixora-bff")
        .contains("prompt=create")
        .contains("code_challenge_method=S256")
        .contains("state=")
        .contains("nonce=");
    assertThat(sessionCookie(start).getValue()).isNotBlank();
  }

  @Test
  void shouldOpenTheRegistrationForm() {
    URI authorizationUri = location(start(ENTRY));

    String page = new KeycloakBrowser().open(authorizationUri);

    assertThat(page).contains("id=\"kc-register-form\"").doesNotContain("id=\"kc-form-login\"");
  }

  @Test
  void shouldCreateSessionAndRedirectToStartPageAfterSignUp() {
    Login signUp = signUp("new.member", "new.member@example.com", "a-long-enough-password");

    assertThat(signUp.redirect().getPath()).isEqualTo("/");
    ResponseCookie after = signUp.after();
    assertThat(after.getValue()).isNotEqualTo(signUp.before().getValue());
    webTestClient
        .get()
        .uri("/api/v1/me")
        .cookie("SESSION", after.getValue())
        .exchange()
        .expectStatus()
        .isOk();
  }
}
