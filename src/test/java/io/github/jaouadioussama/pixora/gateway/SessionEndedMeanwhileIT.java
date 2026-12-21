package io.github.jaouadioussama.pixora.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

/**
 * Requests that load the session and then see it ended by a logout meanwhile: they must not answer
 * {@code 500} when the response commits and the gateway saves the session. Each answer is held at
 * the downstream stub, so every request has loaded the session before the logout runs.
 */
class SessionEndedMeanwhileIT extends AbstractGatewayIT {

  private static final int REQUESTS = 60;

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
  void shouldAnswer200ToStaticRequestsThatOverlapALogout() throws Exception {
    List<Integer> statuses = overlapALogout(WEB, "/chunk-kwcPOsAU.js");

    assertThat(statuses).hasSize(REQUESTS).containsOnly(200);
  }

  @Test
  void shouldNeverAnswer500ToApiRequestsThatOverlapALogout() throws Exception {
    List<Integer> statuses = overlapALogout(USER_SERVICE, "/api/v1/me");

    assertThat(statuses).hasSize(REQUESTS).isSubsetOf(200, 401);
  }

  @Test
  void shouldAnswer200ToStaticRequestWithASessionMissingCreationTime() throws Exception {
    String session = storePartialSession();
    long keysBefore = sessionKeys();

    webTestClient
        .get()
        .uri("/chunk-kwcPOsAU.js")
        .cookie("SESSION", session)
        .exchange()
        .expectStatus()
        .isOk();

    // Answering as without a session must not start a new one, and the broken hash is gone.
    assertThat(sessionKeys()).isEqualTo(keysBefore - 1);
    assertThat(sessionExists(session)).isFalse();
  }

  @Test
  void shouldAnswer401ToApiRequestWithASessionMissingCreationTime() throws Exception {
    String session = storePartialSession();

    webTestClient
        .get()
        .uri("/api/v1/me")
        .cookie("SESSION", session)
        .exchange()
        .expectStatus()
        .isUnauthorized();
    assertThat(USER_SERVICE.requests()).isEmpty();
  }

  @Test
  void shouldTreatLaterRequestsWithTheSameCookieAsSignedOut() throws Exception {
    String session = storePartialSession();
    webTestClient.get().uri("/api/v1/me").cookie("SESSION", session).exchange();

    webTestClient
        .get()
        .uri("/api/v1/me")
        .cookie("SESSION", session)
        .exchange()
        .expectStatus()
        .isUnauthorized();
    assertThat(sessionExists(session)).isFalse();
  }

  /**
   * Holds {@value #REQUESTS} requests in flight, logs out, lets them go and returns their statuses.
   * Then checks that no late save brought the ended session back.
   */
  private List<Integer> overlapALogout(StubService downstream, String path) throws Exception {
    Login login = logIn();
    String session = login.after().getValue();
    String csrf = csrfToken(login);
    downstream.reset();
    downstream.hold();
    WebTestClient client = webTestClient.mutate().responseTimeout(Duration.ofSeconds(30)).build();

    List<Integer> statuses = new ArrayList<>();
    try (ExecutorService callers = Executors.newVirtualThreadPerTaskExecutor()) {
      List<Future<Integer>> requests = new ArrayList<>();
      for (int i = 0; i < REQUESTS; i++) {
        requests.add(callers.submit(() -> statusOf(client, path, session)));
      }
      await().atMost(Duration.ofSeconds(30)).until(() -> downstream.requests().size() == REQUESTS);

      logOut(client, session, csrf);
      downstream.release();
      for (Future<Integer> request : requests) {
        statuses.add(request.get());
      }
    }

    client
        .get()
        .uri("/api/v1/me")
        .cookie("SESSION", session)
        .exchange()
        .expectStatus()
        .isUnauthorized();
    return statuses;
  }

  private static int statusOf(WebTestClient client, String path, String session) {
    return client
        .get()
        .uri(path)
        .cookie("SESSION", session)
        .exchange()
        .returnResult(Void.class)
        .getStatus()
        .value();
  }

  /**
   * A signed-in session whose hash lost {@code creationTime}, as a read racing a logout sees it.
   */
  private String storePartialSession() throws Exception {
    String session = logIn().after().getValue();
    REDIS.execInContainer("redis-cli", "HDEL", sessionKey(session), "creationTime");
    return session;
  }

  private boolean sessionExists(String session) throws Exception {
    return !REDIS
        .execInContainer("redis-cli", "EXISTS", sessionKey(session))
        .getStdout()
        .trim()
        .equals("0");
  }

  private long sessionKeys() throws Exception {
    String keys = REDIS.execInContainer("redis-cli", "KEYS", sessionKey("*")).getStdout().trim();
    return keys.isEmpty() ? 0 : keys.lines().count();
  }

  private static String sessionKey(String session) {
    return "pixora:gateway:session:sessions:" + session;
  }

  /** The form POST the app sends, as in {@code LogoutIT}. */
  private static void logOut(WebTestClient client, String session, String csrf) {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("_csrf", csrf);
    client
        .post()
        .uri("/logout")
        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
        .cookie("SESSION", session)
        .cookie("XSRF-TOKEN", csrf)
        .bodyValue(form)
        .exchange()
        .expectStatus()
        .isFound();
  }
}
