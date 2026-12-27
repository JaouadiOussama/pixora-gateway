package io.github.jaouadioussama.pixora.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * The 32 KB limit on request bodies (ADR-0037). The requests are sent with the JDK's client, which
 * sends a body of unknown length chunked, on a {@code GET} too.
 */
class RequestBodyLimitIT extends AbstractGatewayIT {

  private static final int LIMIT = 32_768;
  private static final String FORM = "application/x-www-form-urlencoded";
  private static final boolean[] WITH_AND_WITHOUT_LENGTH = {false, true};

  private final HttpClient http =
      HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

  @LocalServerPort private int port;

  private String session = "";
  private String token = "";

  @BeforeEach
  void signIn() {
    Login login = logIn();
    session = login.after().getValue();
    token = csrfToken(login);
    USER_SERVICE.reset();
    WEB.reset();
  }

  @Test
  void shouldPassABodyOfExactly32768BytesUnchanged() {
    for (boolean chunked : WITH_AND_WITHOUT_LENGTH) {
      USER_SERVICE.reset();

      var answer = send(write("PATCH", "/api/v1/me", body(LIMIT), chunked));

      assertThat(answer.statusCode()).isEqualTo(200);
      assertThat(USER_SERVICE.requests())
          .singleElement()
          .satisfies(received -> assertThat(received.body()).isEqualTo(body(LIMIT)));
    }
  }

  @Test
  void shouldAnswer413ProblemJsonOneByteOverTheLimit() {
    for (boolean chunked : WITH_AND_WITHOUT_LENGTH) {
      var answer = send(write("PATCH", "/api/v1/me", body(LIMIT + 1), chunked));

      assertThat(answer.statusCode()).isEqualTo(413);
      assertThat(answer.headers().firstValue("Content-Type")).hasValue("application/problem+json");
      assertThat(answer.headers().firstValue("Retry-After")).isEmpty();
      assertThat(answer.body())
          .contains("\"type\":\"about:blank\"", "\"title\":\"Content Too Large\"")
          .contains("\"status\":413", "\"instance\":\"/api/v1/me\"")
          .contains("\"code\":\"CONTENT_TOO_LARGE\"");
    }
    assertThat(USER_SERVICE.requests()).isEmpty();
  }

  @Test
  void shouldAnswer413ToAChunkedGetOverTheLimit() {
    var api = send(write("GET", "/api/v1/me", body(LIMIT + 1), true));
    var publicPage = send(request("GET", "/welcome", body(LIMIT + 1), true));

    assertThat(api.statusCode()).isEqualTo(413);
    assertThat(publicPage.statusCode()).isEqualTo(413);
    assertThat(USER_SERVICE.requests()).isEmpty();
    assertThat(WEB.requests()).isEmpty();
  }

  @Test
  void shouldAnswer401And403Before413() {
    var signedOut = send(request("PATCH", "/api/v1/me", body(LIMIT + 1), true));
    var withoutToken =
        send(
            request("PATCH", "/api/v1/me", body(LIMIT + 1), true)
                .header("Cookie", "SESSION=" + session));

    assertThat(signedOut.statusCode()).isEqualTo(401);
    assertThat(withoutToken.statusCode()).isEqualTo(403);
    assertThat(USER_SERVICE.requests()).isEmpty();
  }

  @Test
  void shouldForwardARequestWithoutABodyAsBefore() {
    var answer = send(request("GET", "/welcome", new byte[0], false));

    assertThat(answer.statusCode()).isEqualTo(200);
    assertThat(WEB.requests())
        .singleElement()
        .satisfies(received -> {
          assertThat(received.body()).isEmpty();
          assertThat(received.headers().getFirst("Transfer-Encoding")).isNull();
        });
  }

  @Test
  void shouldAnswer413NotReadTheFormForTheCsrfTokenOnTheApi() {
    byte[] form = form("a=", 300_000);

    var withHeader = send(write("POST", "/api/v1/me", form, false).header("Content-Type", FORM));
    var withoutHeader =
        send(
            request("POST", "/api/v1/me", form, false)
                .header("Cookie", "SESSION=" + session)
                .header("Content-Type", FORM));

    assertThat(withHeader.statusCode()).isEqualTo(413);
    assertThat(withoutHeader.statusCode()).isEqualTo(403);
    assertThat(USER_SERVICE.requests()).isEmpty();
  }

  @Test
  void shouldNotCountTheCsrfFormFieldOnTheApi() {
    byte[] form = ("_csrf=" + token).getBytes(StandardCharsets.UTF_8);

    var fieldOnly =
        send(
            request("POST", "/api/v1/me", form, false)
                .header("Cookie", "SESSION=" + session)
                .header("Content-Type", FORM));
    var withHeader = send(write("POST", "/api/v1/me", form, false).header("Content-Type", FORM));

    assertThat(fieldOnly.statusCode()).isEqualTo(403);
    assertThat(withHeader.statusCode()).isEqualTo(200);
    // Read for the token, the form would reach the service empty.
    assertThat(USER_SERVICE.requests())
        .singleElement()
        .satisfies(received -> assertThat(received.body()).isEqualTo(form));
  }

  @Test
  void shouldRefuseALogoutFormItCannotReadAndKeepTheSession() {
    byte[][] unreadable = {
      form("_csrf=" + token + "&a=", LIMIT + 1), "_csrf=%zz".getBytes(StandardCharsets.UTF_8)
    };
    for (byte[] form : unreadable) {
      var answer =
          send(
              request("POST", "/logout", form, false)
                  .header("Cookie", "SESSION=" + session)
                  .header("Content-Type", FORM));

      assertThat(answer.statusCode()).isEqualTo(403);
      assertThat(answer.body()).contains("\"code\":\"CSRF_TOKEN_INVALID\"");
    }
    assertThat(send(write("GET", "/api/v1/me", new byte[0], false)).statusCode()).isEqualTo(200);
  }

  private static byte[] body(int size) {
    byte[] body = new byte[size];
    Arrays.fill(body, (byte) 'a');
    return body;
  }

  /** A form of exactly this size, starting with the given fields. */
  private static byte[] form(String start, int size) {
    byte[] form = body(size);
    byte[] fields = start.getBytes(StandardCharsets.UTF_8);
    System.arraycopy(fields, 0, form, 0, fields.length);
    return form;
  }

  private HttpRequest.Builder request(String method, String path, byte[] body, boolean chunked) {
    return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .timeout(Duration.ofSeconds(10))
        .method(
            method,
            chunked
                ? BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body))
                : BodyPublishers.ofByteArray(body));
  }

  /** As the app sends it when signed in: the session cookie and the CSRF header. */
  private HttpRequest.Builder write(String method, String path, byte[] body, boolean chunked) {
    return request(method, path, body, chunked)
        .header("Cookie", "SESSION=" + session)
        .header("X-XSRF-TOKEN", token);
  }

  private HttpResponse<String> send(HttpRequest.Builder request) {
    try {
      return http.send(request.build(), BodyHandlers.ofString());
    } catch (IOException e) {
      throw new IllegalStateException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}
