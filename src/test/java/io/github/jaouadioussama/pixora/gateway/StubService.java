package io.github.jaouadioussama.pixora.gateway;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

/**
 * A downstream service for the routing tests: it answers every request with the same body and
 * remembers what it received, so a test can check what the gateway sent (or that it sent nothing).
 * It can also hold its answers until a test lets them go, to keep requests in flight.
 */
final class StubService {

  /** What the gateway sent: the method, the path with its query, the headers and the body. */
  record Request(String method, String uri, HttpHeaders headers, byte[] body) {}

  private final List<Request> requests = new CopyOnWriteArrayList<>();
  private final DisposableServer server;
  private volatile CompletableFuture<Void> gate = CompletableFuture.completedFuture(null);

  StubService(MediaType contentType, String responseBody) {
    this.server =
        HttpServer.create()
            .host("localhost")
            .port(0)
            .handle((request, response) -> {
              HttpHeaders headers = new HttpHeaders();
              request
                  .requestHeaders()
                  .forEach(header -> headers.add(header.getKey(), header.getValue()));
              return request
                  .receive()
                  .aggregate()
                  .asByteArray()
                  .defaultIfEmpty(new byte[0])
                  .flatMap(body -> {
                    requests.add(
                        new Request(request.method().name(), request.uri(), headers, body));
                    return Mono.fromFuture(gate)
                        .then(
                            response
                                .header("Content-Type", contentType.toString())
                                .sendString(Mono.just(responseBody))
                                .then());
                  });
            })
            .bindNow();
  }

  String url() {
    return "http://localhost:" + server.port();
  }

  List<Request> requests() {
    return List.copyOf(requests);
  }

  void reset() {
    release();
    requests.clear();
  }

  /** Holds the answer to every request that arrives from now on, until {@link #release()}. */
  void hold() {
    gate = new CompletableFuture<>();
  }

  void release() {
    gate.complete(null);
  }
}
