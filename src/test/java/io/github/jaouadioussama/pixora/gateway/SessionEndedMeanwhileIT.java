package io.github.jaouadioussama.pixora.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Requests that load the session and then see it ended by a logout meanwhile: they must not answer
 * {@code 500} when the response commits and the gateway saves the session. Each answer is held at
 * the downstream stub, so every request has loaded the session before the logout runs.
 */
class SessionEndedMeanwhileIT extends AbstractGatewayIT {

  private static final int REQUESTS = 60;

  @LocalServerPort int port;

  private final HttpClient http = HttpClient.newHttpClient();

  @BeforeEach
  void forgetEarlierRequests() {
    WEB.reset();
    USER_SERVICE.reset();
  }

  @AfterEach
  void letGo() {
    WEB.release();
    USER_SERVICE.release();
  }

  @Test
  void shouldAnswer200ToStaticRequestsThatOverlapALogout() {
    List<HttpResponse<String>> answers = overlapALogout(WEB, "/chunk-kwcPOsAU.js");

    assertThat(answers).extracting(HttpResponse::statusCode).containsOnly(200);
  }

  @Test
  void shouldNeverAnswer500ToApiRequestsThatOverlapALogout() {
    List<HttpResponse<String>> answers = overlapALogout(USER_SERVICE, "/api/v1/me");

    assertThat(answers).extracting(HttpResponse::statusCode).containsOnly(200, 401);
  }

  private List<HttpResponse<String>> overlapALogout(StubService downstream, String path) {
    Login login = logIn();
    String session = login.after().getValue();
    String csrf = csrfToken(login);
    downstream.reset();
    downstream.hold();
    List<CompletableFuture<HttpResponse<String>>> requests =
        IntStream.range(0, REQUESTS).mapToObj(i -> send(get(path, session))).toList();
    await().atMost(Duration.ofSeconds(30)).until(() -> downstream.requests().size() == REQUESTS);

    HttpResponse<String> logout = send(logout(session, csrf)).join();
    downstream.release();

    assertThat(logout.statusCode()).isEqualTo(302);
    return requests.stream().map(CompletableFuture::join).toList();
  }

  private CompletableFuture<HttpResponse<String>> send(HttpRequest request) {
    return http.sendAsync(request, BodyHandlers.ofString());
  }

  private HttpRequest get(String path, String session) {
    return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .header("Cookie", "SESSION=" + session)
        .build();
  }

  private HttpRequest logout(String session, String csrf) {
    return HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/logout"))
        .header("Cookie", "SESSION=" + session + "; XSRF-TOKEN=" + csrf)
        .header("X-XSRF-TOKEN", csrf)
        .POST(BodyPublishers.noBody())
        .build();
  }
}
