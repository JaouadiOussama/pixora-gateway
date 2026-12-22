package io.github.jaouadioussama.pixora.gateway.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.github.jaouadioussama.pixora.gateway.config.ProblemJsonResponses;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpResponse;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;
import software.amazon.awssdk.core.async.AsyncResponseTransformer;
import software.amazon.awssdk.core.async.ResponsePublisher;
import software.amazon.awssdk.core.async.SdkPublisher;
import software.amazon.awssdk.services.s3.S3AsyncClient;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import tools.jackson.databind.json.JsonMapper;

class MediaHandlerTest {

  private final S3AsyncClient storage = mock(S3AsyncClient.class);
  private final MediaHandler handler = handler(storage);

  @Test
  @SuppressWarnings("unchecked")
  void shouldAnswerServiceUnavailableWhenTheStreamFailsBeforeTheFirstBytes() {
    Flux<ByteBuffer> broken = Flux.error(new IOException("connection reset"));
    when(storage.getObject(any(Consumer.class), any(AsyncResponseTransformer.class)))
        .thenReturn(
            CompletableFuture.completedFuture(
                new ResponsePublisher<>(
                    GetObjectResponse.builder().contentLength(3L).build(),
                    SdkPublisher.adapt(broken))));
    MockServerWebExchange exchange = photoRequest();

    handler.handle(exchange).block(Duration.ofSeconds(10));

    assertServiceUnavailable(exchange);
  }

  @Test
  void shouldAnswerServiceUnavailableWhenStorageNeverAnswers() throws IOException {
    // The connection is accepted by the system and nothing ever answers on it.
    try (ServerSocket silent = new ServerSocket(0);
        S3AsyncClient client = client(silent.getLocalPort())) {
      MockServerWebExchange exchange = photoRequest();

      handler(client).handle(exchange).block(Duration.ofSeconds(10));

      assertServiceUnavailable(exchange);
    }
  }

  @Test
  void shouldNotCutADownloadThatOutlastsTheTimeouts() {
    DisposableServer slow =
        HttpServer.create()
            .port(0)
            .handle((request, response) ->
                response
                    .header(HttpHeaders.CONTENT_LENGTH, "3")
                    .sendHeaders()
                    .sendString(Mono.just("jpg").delayElement(Duration.ofSeconds(6))))
            .bindNow();
    try (S3AsyncClient client = client(slow.port())) {
      MockServerWebExchange exchange = photoRequest();

      handler(client).handle(exchange).block(Duration.ofSeconds(20));

      assertThat(exchange.getResponse().getBodyAsString().block()).isEqualTo("jpg");
    } finally {
      slow.disposeNow();
    }
  }

  private static MediaHandler handler(S3AsyncClient client) {
    return new MediaHandler(client, "media", new ProblemJsonResponses(new JsonMapper()));
  }

  /** The client as the gateway configures it, against a storage on this port. */
  private static S3AsyncClient client(int port) {
    return new MediaConfig()
        .mediaStorageClient(
            new MediaStorageProperties(
                URI.create("http://localhost:" + port), "us-east-1", "gateway", "x", "media"));
  }

  private static MockServerWebExchange photoRequest() {
    return MockServerWebExchange.from(
        MockServerHttpRequest.get("/media/profiles/01932f4e-7b1a-7c3d-9e8f-0a1b2c3d4e5f/400.jpg"));
  }

  private static void assertServiceUnavailable(MockServerWebExchange exchange) {
    MockServerHttpResponse response = exchange.getResponse();
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    assertThat(response.getHeaders().getCacheControl()).isNull();
    assertThat(response.getHeaders().getContentLength()).isNotEqualTo(3);
    assertThat(response.getBodyAsString().block()).contains("\"code\":\"SERVICE_UNAVAILABLE\"");
  }
}
