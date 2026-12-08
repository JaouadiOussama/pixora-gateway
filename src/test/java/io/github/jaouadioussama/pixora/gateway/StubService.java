package io.github.jaouadioussama.pixora.gateway;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

/**
 * A downstream service for the routing tests: it answers every request with the same body and
 * remembers what it received, so a test can check what the gateway sent (or that it sent nothing).
 */
final class StubService {

  /** What the gateway sent: the method, the path with its query, and the headers. */
  record Request(String method, String uri, HttpHeaders headers) {}

  private final List<Request> requests = new CopyOnWriteArrayList<>();
  private final DisposableServer server;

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
              requests.add(new Request(request.method().name(), request.uri(), headers));
              return response
                  .header("Content-Type", contentType.toString())
                  .sendString(Mono.just(responseBody));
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
    requests.clear();
  }
}
