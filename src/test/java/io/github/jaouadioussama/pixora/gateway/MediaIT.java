package io.github.jaouadioussama.pixora.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verifyNoInteractions;

import java.net.URI;
import java.time.Duration;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.async.AsyncRequestBody;
import software.amazon.awssdk.core.async.AsyncResponseTransformer;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3AsyncClient;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

/** {@code /media/**} against a real SeaweedFS, with a gateway key that can only read. */
class MediaIT extends AbstractGatewayIT {

  private static final String ID = "01932f4e-7b1a-7c3d-9e8f-0a1b2c3d4e5f";
  private static final String KEY = "profiles/" + ID + "/400.jpg";

  /** Larger than one network buffer, so the answer is streamed in several parts. */
  private static final byte[] PHOTO = new byte[1_000_000];

  private static final GenericContainer<?> STORAGE =
      new GenericContainer<>("chrislusf/seaweedfs:4.59")
          .withExposedPorts(8333)
          .withCopyToContainer(
              Transferable.of(
                  """
                  {"identities": [
                    {"name": "admin", "actions": ["Admin"],
                     "credentials": [{"accessKey": "admin", "secretKey": "test-only-admin"}]},
                    {"name": "gateway", "actions": ["Read:media"],
                     "credentials": [{"accessKey": "gateway", "secretKey": "test-only-gateway"}]}
                  ]}
                  """),
              "/etc/seaweedfs/s3.json")
          .withCommand("server", "-dir=/data", "-s3", "-s3.config=/etc/seaweedfs/s3.json")
          .waitingFor(Wait.forHttp("/status").forPort(8333));

  static {
    new Random(1).nextBytes(PHOTO);
    STORAGE.start();
  }

  @DynamicPropertySource
  static void storageProperties(DynamicPropertyRegistry registry) {
    registry.add("S3_ENDPOINT", MediaIT::storageUrl);
  }

  @MockitoSpyBean private S3AsyncClient storage;

  @LocalServerPort private int port;

  @BeforeAll
  static void storeAPhoto() {
    try (S3AsyncClient admin =
        S3AsyncClient.builder()
            .endpointOverride(URI.create(storageUrl()))
            .region(Region.US_EAST_1)
            .credentialsProvider(
                StaticCredentialsProvider.create(
                    AwsBasicCredentials.create("admin", "test-only-admin")))
            .forcePathStyle(true)
            .build()) {
      // The volume server can register a moment after the S3 port answers.
      Awaitility.await()
          .atMost(Duration.ofSeconds(30))
          .ignoreExceptions()
          .until(() -> {
            admin.createBucket(bucket -> bucket.bucket("media")).join();
            return true;
          });
      Awaitility.await()
          .atMost(Duration.ofSeconds(30))
          .ignoreExceptions()
          .until(() -> {
            // Stored with another type: the gateway takes the type from the key, not from here.
            admin
                .putObject(
                    put -> put.bucket("media").key(KEY).contentType("text/html"),
                    AsyncRequestBody.fromBytes(PHOTO))
                .join();
            return true;
          });
    }
  }

  @Test
  void shouldServeTheStoredBytesUnchangedToAnySignedInUser() {
    webTestClient
        .mutate()
        .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(2 * PHOTO.length))
        .build()
        .get()
        .uri("/media/" + KEY)
        .cookie("SESSION", session())
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody(byte[].class)
        .isEqualTo(PHOTO);
  }

  @Test
  void shouldSendTheMediaHeadersOnGetAndHead() {
    String session = session();

    for (HttpMethod method : new HttpMethod[] {HttpMethod.GET, HttpMethod.HEAD}) {
      HttpHeaders headers =
          webTestClient
              .method(method)
              .uri("/media/" + KEY)
              .cookie("SESSION", session)
              .exchange()
              .expectStatus()
              .isOk()
              .returnResult(byte[].class)
              .getResponseHeaders();

      assertThat(headers.getCacheControl()).isEqualTo("private, max-age=31536000, immutable");
      assertThat(headers.getContentType()).isEqualTo(MediaType.IMAGE_JPEG);
      assertThat(headers.getContentLength()).isEqualTo(PHOTO.length);
      assertThat(headers.get("X-Content-Type-Options")).containsExactly("nosniff");
      assertThat(headers.get("Content-Security-Policy"))
          .containsExactly("default-src 'none'; sandbox");
    }
  }

  @Test
  void shouldAnswerUnauthorizedWithoutReadingStorageWhenSignedOut() {
    for (HttpMethod method : new HttpMethod[] {HttpMethod.GET, HttpMethod.HEAD}) {
      webTestClient
          .method(method)
          .uri("/media/" + KEY)
          .exchange()
          .expectStatus()
          .isUnauthorized()
          .expectHeader()
          .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
    }

    verifyNoInteractions(storage);
  }

  @Test
  void shouldAnswerNotFoundWithoutCacheHeadersWhenTheKeyIsMissing() {
    String session = session();
    String missing = "/media/profiles/" + ID + "/128.jpg";

    webTestClient
        .head()
        .uri(missing)
        .cookie("SESSION", session)
        .exchange()
        .expectStatus()
        .isNotFound();
    webTestClient
        .get()
        .uri(missing)
        .cookie("SESSION", session)
        .exchange()
        .expectStatus()
        .isNotFound()
        .expectHeader()
        .value(HttpHeaders.CACHE_CONTROL, value -> assertThat(value).contains("no-store"))
        .expectBody()
        .jsonPath("$.code")
        .isEqualTo("NOT_FOUND");
  }

  @Test
  void shouldNotReadStorageWhenThePathIsNotAllowed() {
    String session = session();

    for (String path :
        new String[] {
          "/media", "/media/", "/media/profiles/" + ID + "/", "/media/profiles/" + ID + "/400.png"
        }) {
      webTestClient
          .get()
          .uri(path)
          .cookie("SESSION", session)
          .exchange()
          .expectStatus()
          .isNotFound();
    }
    // Spring Security's firewall refuses these before the gateway looks at them.
    for (String path :
        new String[] {
          "/media/profiles%2F" + ID + "/400.jpg",
          "/media/profiles%5C" + ID + "/400.jpg",
          "/media/profiles%252F" + ID + "/400.jpg",
          "/media/profiles/%2E%2E/profiles/" + ID + "/400.jpg"
        }) {
      webTestClient
          .get()
          .uri(URI.create("http://localhost:" + port + path))
          .cookie("SESSION", session)
          .exchange()
          .expectStatus()
          .isBadRequest();
    }

    verifyNoInteractions(storage);
  }

  @Test
  void shouldAnswerNotFoundToOtherMethodsWithoutProxyingToTheWebApp() {
    Login login = logIn();
    ResponseCookie csrf = csrfCookie(login);
    WEB.reset();

    for (HttpMethod method :
        new HttpMethod[] {HttpMethod.POST, HttpMethod.PUT, HttpMethod.DELETE, HttpMethod.OPTIONS}) {
      webTestClient
          .method(method)
          .uri("/media/" + KEY)
          .cookie("SESSION", login.after().getValue())
          .header("X-XSRF-TOKEN", csrf.getValue())
          .exchange()
          .expectStatus()
          .isNotFound();
    }

    assertThat(WEB.requests()).isEmpty();
    verifyNoInteractions(storage);
  }

  @Test
  void shouldAnswerServiceUnavailableWhenStorageFails() {
    doReturn(CompletableFuture.failedFuture(S3Exception.builder().statusCode(403).build()))
        .when(storage)
        .getObject(any(GetObjectRequest.class), any(AsyncResponseTransformer.class));

    webTestClient
        .get()
        .uri("/media/" + KEY)
        .cookie("SESSION", session())
        .exchange()
        .expectStatus()
        .isEqualTo(503)
        .expectHeader()
        .value(HttpHeaders.CACHE_CONTROL, value -> assertThat(value).contains("no-store"))
        .expectBody()
        .jsonPath("$.code")
        .isEqualTo("SERVICE_UNAVAILABLE");
  }

  private String session() {
    return logIn().after().getValue();
  }

  private static String storageUrl() {
    return "http://localhost:" + STORAGE.getMappedPort(8333);
  }
}
