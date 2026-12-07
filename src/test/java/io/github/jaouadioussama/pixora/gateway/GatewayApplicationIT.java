package io.github.jaouadioussama.pixora.gateway;

import org.junit.jupiter.api.Test;

class GatewayApplicationIT extends AbstractGatewayIT {

  @Test
  void shouldReportHealthUpWhenTheApplicationStarts() {
    webTestClient
        .get()
        .uri("/actuator/health")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.status")
        .isEqualTo("UP");
  }

  @Test
  void shouldExposeOnlyTheHealthEndpoint() {
    Login login = logIn();

    webTestClient
        .get()
        .uri("/actuator/env")
        .cookie("SESSION", login.after().getValue())
        .exchange()
        .expectStatus()
        .isNotFound();
  }
}
