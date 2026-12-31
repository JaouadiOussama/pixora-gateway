package io.github.jaouadioussama.pixora.gateway.config;

import static org.assertj.core.api.Assertions.assertThat;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.PooledByteBufAllocator;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.core.io.buffer.NettyDataBufferFactory;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Flux;
import tools.jackson.databind.json.JsonMapper;

class RequestBodyLimitFilterTest {

  private static final int LIMIT = 32_768;

  private final RequestBodyLimitFilter filter =
      new RequestBodyLimitFilter(new ProblemJsonResponses(JsonMapper.builder().build()));
  private final NettyDataBufferFactory buffers =
      new NettyDataBufferFactory(PooledByteBufAllocator.DEFAULT);
  private final List<ByteBuf> chunks = new ArrayList<>();
  private final AtomicReference<byte[]> passedOn = new AtomicReference<>();

  @Test
  void shouldRefuseAContentLengthOverTheLimitWithoutReadingTheBody() {
    AtomicBoolean read = new AtomicBoolean();
    Flux<DataBuffer> body =
        Flux.defer(() -> Flux.just(chunk(1))).doOnSubscribe(s -> read.set(true));

    MockServerWebExchange exchange =
        filter(MockServerHttpRequest.patch("/api/v1/me").contentLength(LIMIT + 1).body(body));

    assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
    assertThat(read).isFalse();
    assertThat(passedOn.get()).isNull();
  }

  @Test
  void shouldPassOn32768ChunksOfOneByteUnchanged() {
    Flux<DataBuffer> body = Flux.range(0, LIMIT).map(i -> chunk(1, i.byteValue()));

    filter(MockServerHttpRequest.patch("/api/v1/me").body(body));

    byte[] expected = new byte[LIMIT];
    for (int i = 0; i < LIMIT; i++) {
      expected[i] = (byte) i;
    }
    assertThat(passedOn.get()).isEqualTo(expected);
    assertThat(chunks).hasSize(LIMIT).allMatch(chunk -> chunk.refCnt() == 0);
  }

  @Test
  void shouldReleaseEachChunkAsItArrives() {
    List<Integer> heldWhenTheNextArrived = new ArrayList<>();
    Flux<DataBuffer> body =
        Flux.range(0, 3)
            .map(i -> {
              heldWhenTheNextArrived.add((int) chunks.stream().filter(c -> c.refCnt() > 0).count());
              return chunk(10);
            });

    filter(MockServerHttpRequest.patch("/api/v1/me").body(body));

    assertThat(heldWhenTheNextArrived).containsExactly(0, 0, 0);
  }

  @Test
  void shouldStopReadingAndAnswer413AtTheFirstByteOverTheLimit() {
    Flux<DataBuffer> body = Flux.just(LIMIT, 1, 1).map(this::chunk);

    MockServerWebExchange exchange = filter(MockServerHttpRequest.patch("/api/v1/me").body(body));

    assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
    assertThat(passedOn.get()).isNull();
    assertThat(chunks).hasSize(2).allMatch(chunk -> chunk.refCnt() == 0);
  }

  private DataBuffer chunk(int size) {
    return chunk(size, (byte) 'a');
  }

  private DataBuffer chunk(int size, byte value) {
    DataBuffer chunk = buffers.allocateBuffer(size);
    for (int i = 0; i < size; i++) {
      chunk.write(value);
    }
    chunks.add(NettyDataBufferFactory.toByteBuf(chunk));
    return chunk;
  }

  /** Runs the filter, keeping the body that reaches the rest of the chain. */
  private MockServerWebExchange filter(MockServerHttpRequest request) {
    MockServerWebExchange exchange = MockServerWebExchange.from(request);
    filter
        .filter(
            exchange,
            passed ->
                DataBufferUtils.join(passed.getRequest().getBody())
                    .doOnNext(body -> {
                      byte[] bytes = new byte[body.readableByteCount()];
                      body.read(bytes);
                      DataBufferUtils.release(body);
                      passedOn.set(bytes);
                    })
                    .then())
        .block();
    return exchange;
  }
}
