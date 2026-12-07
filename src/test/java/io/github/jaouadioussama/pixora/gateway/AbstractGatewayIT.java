package io.github.jaouadioussama.pixora.gateway;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.MediaType;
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

  private static final Pattern ACCESS_TOKEN = Pattern.compile("\"access_token\":\"([^\"]+)\"");

  protected static final String USERNAME = "sara";
  protected static final String PASSWORD = "test-only-password";

  @ServiceConnection(name = "redis")
  protected static final GenericContainer<?> REDIS =
      new GenericContainer<>("redis:8.12.0-alpine").withExposedPorts(6379);

  protected static final GenericContainer<?> KEYCLOAK =
      new GenericContainer<>("quay.io/keycloak/keycloak:26.8.2")
          .withExposedPorts(8080)
          .withEnv("KC_BOOTSTRAP_ADMIN_USERNAME", "admin")
          .withEnv("KC_BOOTSTRAP_ADMIN_PASSWORD", "test-only-admin")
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
    registry.add("KEYCLOAK_ISSUER_URI", () -> keycloakUrl("/realms/pixora"));
    registry.add("PIXORA_BFF_SECRET", () -> CLIENT_SECRET);
  }

  @Autowired protected WebTestClient webTestClient;

  /** Logs in as the test user: what the browser does in authentication.md, section 3. */
  protected Login logIn() {
    return logIn(null);
  }

  /**
   * Logs in after the browser first asked for {@code firstPath}, which sends it to the login; a
   * {@code null} path starts at the login entry directly.
   */
  protected Login logIn(@Nullable String firstPath) {
    ResponseCookie saved = null;
    if (firstPath != null) {
      // Without a request cache the login redirect needs no session, so there may be no cookie yet.
      saved =
          webTestClient
              .get()
              .uri(firstPath)
              .accept(MediaType.TEXT_HTML)
              .exchange()
              .expectStatus()
              .isFound()
              .expectBody()
              .isEmpty()
              .getResponseCookies()
              .getFirst("SESSION");
    }
    ResponseCookie sessionBeforeLogin = saved;
    WebTestClient.RequestHeadersSpec<?> entry =
        webTestClient
            .get()
            .uri("/oauth2/authorization/keycloak")
            .cookies(cookies -> {
              if (sessionBeforeLogin != null) {
                cookies.add("SESSION", sessionBeforeLogin.getValue());
              }
            });
    EntityExchangeResult<Void> start =
        entry.exchange().expectStatus().isFound().expectBody().isEmpty();
    URI authorizationUri = location(start);
    ResponseCookie before =
        sessionBeforeLogin != null && start.getResponseCookies().getFirst("SESSION") == null
            ? sessionBeforeLogin
            : sessionCookie(start);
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

  /** The CSRF cookie the gateway sets on a response to a signed-in request. */
  protected ResponseCookie csrfCookie(Login login) {
    ResponseCookie cookie =
        webTestClient
            .get()
            .uri("/api/v1/me")
            .cookie("SESSION", login.after().getValue())
            .exchange()
            .returnResult(Void.class)
            .getResponseCookies()
            .getFirst("XSRF-TOKEN");
    if (cookie == null) {
      throw new IllegalStateException("No XSRF-TOKEN cookie");
    }
    return cookie;
  }

  protected String csrfToken(Login login) {
    return csrfCookie(login).getValue();
  }

  /** Ends every Keycloak session, as an admin would: the refresh token stops working. */
  protected void endKeycloakSessions() throws IOException, InterruptedException {
    HttpClient http = HttpClient.newHttpClient();
    HttpResponse<String> token =
        http.send(
            HttpRequest.newBuilder(
                    URI.create(keycloakUrl("/realms/master/protocol/openid-connect/token")))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(
                    BodyPublishers.ofString(
                        "grant_type=password&client_id=admin-cli&username=admin"
                            + "&password=test-only-admin"))
                .build(),
            BodyHandlers.ofString());
    Matcher accessToken = ACCESS_TOKEN.matcher(token.body());
    if (!accessToken.find()) {
      throw new IllegalStateException("No admin token: " + token.statusCode());
    }
    HttpResponse<String> logout =
        http.send(
            HttpRequest.newBuilder(URI.create(keycloakUrl("/admin/realms/pixora/logout-all")))
                .header("Authorization", "Bearer " + accessToken.group(1))
                .POST(BodyPublishers.noBody())
                .build(),
            BodyHandlers.ofString());
    if (logout.statusCode() / 100 != 2) {
      throw new IllegalStateException("Keycloak logout-all answered " + logout.statusCode());
    }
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
