package io.github.jaouadioussama.pixora.gateway.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.github.jaouadioussama.pixora.gateway.config.ProblemJsonResponses;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;
import software.amazon.awssdk.core.async.AsyncResponseTransformer;
import software.amazon.awssdk.core.async.ResponsePublisher;
import software.amazon.awssdk.core.async.SdkPublisher;
import software.amazon.awssdk.services.s3.S3AsyncClient;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import tools.jackson.databind.json.JsonMapper;

class MediaHandlerTest {

  private final S3AsyncClient storage = mock(S3AsyncClient.class);
  private final MediaHandler handler =
      new MediaHandler(storage, "media", new ProblemJsonResponses(new JsonMapper()));

  @Test
  @SuppressWarnings("unchecked")
  void shouldNotMarkTheAnswerCacheableWhenTheStreamFailsBeforeTheFirstBytes() {
    Flux<ByteBuffer> broken = Flux.error(new IOException("connection reset"));
    when(storage.getObject(any(Consumer.class), any(AsyncResponseTransformer.class)))
        .thenReturn(
            CompletableFuture.completedFuture(
                new ResponsePublisher<>(
                    GetObjectResponse.builder().contentLength(3L).build(),
                    SdkPublisher.adapt(broken))));
    MockServerWebExchange exchange =
        MockServerWebExchange.from(
            MockServerHttpRequest.get(
                "/media/profiles/01932f4e-7b1a-7c3d-9e8f-0a1b2c3d4e5f/400.jpg"));

    StepVerifier.create(handler.handle(exchange)).verifyError(IOException.class);

    assertThat(exchange.getResponse().getHeaders().getFirst(HttpHeaders.CACHE_CONTROL)).isNull();
  }
}
