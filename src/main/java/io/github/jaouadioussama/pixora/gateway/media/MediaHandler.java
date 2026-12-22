package io.github.jaouadioussama.pixora.gateway.media;

import io.github.jaouadioussama.pixora.gateway.config.ProblemJsonResponses;
import java.nio.ByteBuffer;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebHandler;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import software.amazon.awssdk.core.async.AsyncResponseTransformer;
import software.amazon.awssdk.services.s3.S3AsyncClient;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

/**
 * Streams a photo from the {@code media} bucket for {@code GET} and {@code HEAD}; anything else
 * under {@code /media/**} is {@code 404}. Spring Security has already checked the session.
 */
class MediaHandler implements WebHandler {

  private static final Logger log = LoggerFactory.getLogger(MediaHandler.class);

  private final S3AsyncClient storage;
  private final String bucket;
  private final ProblemJsonResponses problems;

  MediaHandler(S3AsyncClient storage, String bucket, ProblemJsonResponses problems) {
    this.storage = storage;
    this.bucket = bucket;
    this.problems = problems;
  }

  /** What storage answered: the size and, for {@code GET}, the bytes as they arrive. */
  private record Photo(long length, Flux<ByteBuffer> bytes) {}

  @Override
  public Mono<Void> handle(ServerWebExchange exchange) {
    HttpMethod method = exchange.getRequest().getMethod();
    String key = MediaKey.fromPath(exchange.getRequest().getPath().value()).orElse(null);
    if (key == null || !(HttpMethod.GET.equals(method) || HttpMethod.HEAD.equals(method))) {
      return problems.notFound(exchange);
    }
    // A failure can still get its own status until the first bytes of the answer are out.
    return (HttpMethod.HEAD.equals(method) ? head(key) : get(key))
        .map(photo -> send(exchange, key, photo))
        .onErrorResume(NoSuchKeyException.class, missing -> Mono.just(problems.notFound(exchange)))
        .onErrorResume(error -> Mono.just(unavailable(exchange, key, error)))
        .flatMap(Function.identity());
  }

  private Mono<Photo> head(String key) {
    return Mono.fromFuture(() -> storage.headObject(request -> request.bucket(bucket).key(key)))
        .map(object -> new Photo(object.contentLength(), Flux.empty()));
  }

  private Mono<Photo> get(String key) {
    return Mono.fromFuture(() ->
            storage.getObject(
                request -> request.bucket(bucket).key(key), AsyncResponseTransformer.toPublisher()))
        .map(object -> new Photo(object.response().contentLength(), Flux.from(object)));
  }

  private Mono<Void> send(ServerWebExchange exchange, String key, Photo photo) {
    ServerHttpResponse response = exchange.getResponse();
    HttpHeaders headers = response.getHeaders();
    // Every allowed key is a JPEG: the type comes from the pattern, never from storage.
    headers.setContentType(MediaType.IMAGE_JPEG);
    headers.setContentLength(photo.length());
    headers.setCacheControl("private, max-age=31536000, immutable");
    headers.set("X-Content-Type-Options", "nosniff");
    headers.set("Content-Security-Policy", "default-src 'none'; sandbox");
    return response
        .writeWith(photo.bytes().map(response.bufferFactory()::wrap))
        // The stream can break before the first bytes: the same failure, so the same answer.
        .onErrorResume(
            error -> !response.isCommitted(),
            error -> {
              headers.remove(HttpHeaders.CACHE_CONTROL);
              headers.remove(HttpHeaders.CONTENT_LENGTH);
              headers.remove("Content-Security-Policy");
              return unavailable(exchange, key, error);
            });
  }

  private Mono<Void> unavailable(ServerWebExchange exchange, String key, Throwable error) {
    log.warn("Reading {} from storage failed, answering 503", key, error);
    return problems.serviceUnavailable(exchange);
  }
}
