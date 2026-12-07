package io.github.jaouadioussama.pixora.gateway;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "SESSION_IDLE_TIMEOUT=3s")
class IdleTimeoutIT extends AbstractGatewayIT {

  @Test
  void shouldAnswer401AfterTheIdleTimeout() throws InterruptedException {
    Login login = logIn();

    Thread.sleep(Duration.ofSeconds(4));

    webTestClient
        .get()
        .uri("/api/v1/me")
        .cookie("SESSION", login.after().getValue())
        .exchange()
        .expectStatus()
        .isUnauthorized()
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
  }
}
