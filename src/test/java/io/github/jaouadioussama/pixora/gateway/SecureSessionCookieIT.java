package io.github.jaouadioussama.pixora.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.ResponseCookie;

@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "SESSION_COOKIE_SECURE=true")
class SecureSessionCookieIT extends AbstractGatewayIT {

  @Test
  void shouldSetSecureCookieWhenConfiguredOutsideLocalhost() {
    Login login = logIn();

    for (ResponseCookie cookie : new ResponseCookie[] {login.before(), login.after()}) {
      assertThat(cookie.isSecure()).isTrue();
    }
  }
}
