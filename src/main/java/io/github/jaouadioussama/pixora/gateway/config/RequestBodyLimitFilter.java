package io.github.jaouadioussama.pixora.gateway.config;

import java.nio.ByteBuffer;
import org.jspecify.annotations.Nullable;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Refuses a request body over 32 KB with {@code 413} before any service gets it (ADR-0037, rules 1
 * and 2). A request that gives no {@code Content-Length} is read here first, up to the limit, and
 * then passed on.
 */
class RequestBodyLimitFilter implements GlobalFilter, Ordered {

  private static final int MAX_BYTES = 32 * 1024;

  private final ProblemJsonResponses problems;

  RequestBodyLimitFilter(ProblemJsonResponses problems) {
    this.problems = problems;
  }

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
    long declared = exchange.getRequest().getHeaders().getContentLength();
    if (declared > MAX_BYTES) {
      return problems.contentTooLarge(exchange);
    }
    if (declared >= 0) {
      // The server reads no more than the length the request gave.
      return chain.filter(exchange);
    }
    KeptBody body = new KeptBody();
    return exchange
        .getRequest()
        .getBody()
        .all(body::add)
        .flatMap(fits ->
            fits ? chain.filter(withBody(exchange, body)) : problems.contentTooLarge(exchange));
  }

  /** Before every route filter, so nothing else happens for a request that is refused. */
  @Override
  public int getOrder() {
    return Ordered.HIGHEST_PRECEDENCE;
  }

  private static ServerWebExchange withBody(ServerWebExchange exchange, KeptBody body) {
    DataBufferFactory buffers = exchange.getResponse().bufferFactory();
    return exchange
        .mutate()
        .request(
            new ServerHttpRequestDecorator(exchange.getRequest()) {
              @Override
              public Flux<DataBuffer> getBody() {
                return body.replay(buffers);
              }
            })
        .build();
  }

  /**
   * The body read so far, in one array. Each chunk is copied and released at once, so many tiny
   * chunks cost no more memory than a few large ones, which {@code DataBufferUtils.join} can't do.
   */
  private static final class KeptBody {

    private byte @Nullable [] bytes;
    private int size;

    /** Keeps the chunk, or answers {@code false} if the body would go over the limit. */
    boolean add(DataBuffer chunk) {
      try {
        int length = chunk.readableByteCount();
        if (length > MAX_BYTES - size) {
          return false;
        }
        if (bytes == null) {
          bytes = new byte[MAX_BYTES];
        }
        chunk.read(bytes, size, length);
        size += length;
        return true;
      } finally {
        DataBufferUtils.release(chunk);
      }
    }

    Flux<DataBuffer> replay(DataBufferFactory buffers) {
      byte[] kept = bytes;
      return kept == null
          ? Flux.empty()
          : Flux.defer(() -> Flux.just(buffers.wrap(ByteBuffer.wrap(kept, 0, size))));
    }
  }
}
