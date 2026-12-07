package io.github.jaouadioussama.pixora.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseCookie;

class SessionCookieIT extends AbstractGatewayIT {

  @Test
  void shouldSetHttpOnlySameSiteLaxSecureCookie() {
    Login login = logIn();

    for (ResponseCookie cookie : new ResponseCookie[] {login.before(), login.after()}) {
      assertThat(cookie.isHttpOnly()).isTrue();
      assertThat(cookie.getSameSite()).isEqualTo("Lax");
      assertThat(cookie.getPath()).isEqualTo("/");
      assertThat(cookie.isSecure()).isTrue();
    }
  }
}
