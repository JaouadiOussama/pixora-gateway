package io.github.jaouadioussama.pixora.gateway;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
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
// Object storage for the context to start; MediaIT points these at a real one.
@TestPropertySource(
    properties = {
      "S3_ENDPOINT=http://localhost:1",
      "S3_ACCESS_KEY=gateway",
      "S3_SECRET_KEY=test-only-gateway"
    })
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

  /** Stands in for user-service and for pixora-web: the gateway routes to them over HTTP. */
  protected static final StubService USER_SERVICE =
      new StubService(MediaType.APPLICATION_JSON, "{\"username\":\"sara\"}");

  protected static final StubService WEB = new StubService(MediaType.TEXT_HTML, "<html></html>");

  static {
    REDIS.start();
    KEYCLOAK.start();
  }

  @DynamicPropertySource
  static void containerProperties(DynamicPropertyRegistry registry) {
    registry.add("KEYCLOAK_ISSUER_URI", () -> keycloakUrl("/realms/pixora"));
    registry.add("PIXORA_BFF_SECRET", () -> CLIENT_SECRET);
    registry.add("USER_SERVICE_URL", USER_SERVICE::url);
    registry.add("WEB_URL", WEB::url);
  }

  @Autowired protected WebTestClient webTestClient;

  /** Logs in as the test user: what the browser does in authentication.md, section 3. */
  protected Login logIn() {
    return enter(
        "/oauth2/authorization/keycloak",
        (browser, authorizationUri) -> browser.signIn(authorizationUri, USERNAME, PASSWORD));
  }

  /** Signs up a new user: the same flow, started on the sign-up entry (section 6). */
  protected Login signUp(String username, String email, String password) {
    return enter(
        "/oauth2/signup/keycloak",
        (browser, authorizationUri) -> browser.signUp(authorizationUri, username, email, password));
  }

  /** What the gateway answers on an entry: a redirect to Keycloak and the first session cookie. */
  protected EntityExchangeResult<Void> start(String entry) {
    return webTestClient
        .get()
        .uri(entry)
        .exchange()
        .expectStatus()
        .isFound()
        .expectBody()
        .isEmpty();
  }

  private Login enter(String entry, BiFunction<KeycloakBrowser, URI, URI> keycloakSteps) {
    EntityExchangeResult<Void> start = start(entry);
    URI authorizationUri = location(start);
    ResponseCookie before = sessionCookie(start);
    KeycloakBrowser browser = new KeycloakBrowser();
    URI callback = keycloakSteps.apply(browser, authorizationUri);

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
    return new Login(authorizationUri, before, sessionCookie(end), location(end), browser);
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

  protected static URI location(EntityExchangeResult<?> result) {
    URI location = result.getResponseHeaders().getLocation();
    if (location == null) {
      throw new IllegalStateException("No Location header");
    }
    return location;
  }

  protected static ResponseCookie sessionCookie(EntityExchangeResult<?> result) {
    ResponseCookie cookie = result.getResponseCookies().getFirst("SESSION");
    if (cookie == null) {
      throw new IllegalStateException("No SESSION cookie");
    }
    return cookie;
  }

  /**
   * The outcome of a login: the authorization URI the gateway sent the browser to, the session
   * cookie before and after the login, where the gateway redirected at the end, and the browser
   * that holds Keycloak's own session cookies.
   */
  protected record Login(
      URI authorizationUri,
      ResponseCookie before,
      ResponseCookie after,
      URI redirect,
      KeycloakBrowser browser) {}
}
