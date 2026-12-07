package io.github.jaouadioussama.pixora.gateway;

import java.net.URI;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.ResponseCookie;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;

/**
 * Starts the gateway against a real Redis and a real Keycloak with the test realm. The containers
 * are singletons: they start once and are shared by every integration test.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
public abstract class AbstractGatewayIT {

  /** The client secret of {@code pixora-bff} in {@code keycloak/pixora-realm.json}. */
  protected static final String CLIENT_SECRET = "test-only-secret";

  protected static final String USERNAME = "sara";
  protected static final String PASSWORD = "test-only-password";

  protected static final GenericContainer<?> REDIS =
      new GenericContainer<>("redis:8.12.0-alpine").withExposedPorts(6379);

  protected static final GenericContainer<?> KEYCLOAK =
      new GenericContainer<>("quay.io/keycloak/keycloak:26.8.2")
          .withExposedPorts(8080)
          .withCommand("start-dev", "--import-realm")
          .withCopyFileToContainer(
              MountableFile.forClasspathResource("keycloak/pixora-realm.json"),
              "/opt/keycloak/data/import/pixora-realm.json")
          .waitingFor(Wait.forHttp("/realms/pixora").forPort(8080))
          .withStartupTimeout(Duration.ofMinutes(3));

  static {
    REDIS.start();
    KEYCLOAK.start();
  }

  @DynamicPropertySource
  static void containerProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.data.redis.host", REDIS::getHost);
    registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    registry.add("KEYCLOAK_ISSUER_URI", () -> keycloakUrl("/realms/pixora"));
    registry.add("PIXORA_BFF_SECRET", () -> CLIENT_SECRET);
  }

  @Autowired protected WebTestClient webTestClient;

  /** Logs in as the test user: what the browser does in authentication.md, section 3. */
  protected Login logIn() {
    EntityExchangeResult<Void> start =
        webTestClient
            .get()
            .uri("/oauth2/authorization/keycloak")
            .exchange()
            .expectStatus()
            .isFound()
            .expectBody()
            .isEmpty();
    URI authorizationUri = location(start);
    ResponseCookie before = sessionCookie(start);
    URI callback = new KeycloakBrowser().signIn(authorizationUri, USERNAME, PASSWORD);

    EntityExchangeResult<Void> end =
        webTestClient
            .get()
            .uri(callback)
            .cookie("SESSION", before.getValue())
            .exchange()
            .expectStatus()
            .isFound()
            .expectBody()
            .isEmpty();
    return new Login(authorizationUri, before, sessionCookie(end), location(end));
  }

  protected static String keycloakUrl(String path) {
    return "http://localhost:" + KEYCLOAK.getMappedPort(8080) + path;
  }

  private static URI location(EntityExchangeResult<?> result) {
    URI location = result.getResponseHeaders().getLocation();
    if (location == null) {
      throw new IllegalStateException("No Location header");
    }
    return location;
  }

  private static ResponseCookie sessionCookie(EntityExchangeResult<?> result) {
    ResponseCookie cookie = result.getResponseCookies().getFirst("SESSION");
    if (cookie == null) {
      throw new IllegalStateException("No SESSION cookie");
    }
    return cookie;
  }

  /**
   * The outcome of a login: the authorization URI the gateway sent the browser to, the session
   * cookie before and after the login, and where the gateway redirected at the end.
   */
  protected record Login(
      URI authorizationUri, ResponseCookie before, ResponseCookie after, URI redirect) {}
}
