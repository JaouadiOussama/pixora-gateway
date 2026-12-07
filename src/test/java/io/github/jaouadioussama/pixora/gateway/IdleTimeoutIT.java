package io.github.jaouadioussama.pixora.gateway;

import static org.awaitility.Awaitility.await;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "SESSION_IDLE_TIMEOUT=3s")
class IdleTimeoutIT extends AbstractGatewayIT {

  @Test
  void shouldAnswer401AfterTheIdleTimeout() throws Exception {
    Login login = logIn();

    // Not by polling the API: every call with the cookie would reset the idle timer.
    String key = "pixora:gateway:session:sessions:" + login.after().getValue();
    await()
        .atMost(Duration.ofSeconds(10))
        .until(
            () -> REDIS.execInContainer("redis-cli", "EXISTS", key).getStdout().trim().equals("0"));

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
