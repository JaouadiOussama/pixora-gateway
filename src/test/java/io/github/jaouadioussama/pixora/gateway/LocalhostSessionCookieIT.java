package io.github.jaouadioussama.pixora.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.ResponseCookie;

@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "SESSION_COOKIE_SECURE=false")
class LocalhostSessionCookieIT extends AbstractGatewayIT {

  @Test
  void shouldDropSecureOnlyWhenTurnedOffForLocalhost() {
    Login login = logIn();

    for (ResponseCookie cookie : new ResponseCookie[] {login.before(), login.after()}) {
      assertThat(cookie.isSecure()).isFalse();
    }
  }
}
