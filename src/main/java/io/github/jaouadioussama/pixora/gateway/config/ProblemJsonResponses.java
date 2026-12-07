package io.github.jaouadioussama.pixora.gateway.config;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/** Writes the gateway's own errors as RFC 9457 problem details (conventions.md, section 4.5). */
final class ProblemJsonResponses {

  private final JsonMapper jsonMapper;

  ProblemJsonResponses(JsonMapper jsonMapper) {
    this.jsonMapper = jsonMapper;
  }

  /** {@code 401} with the code {@code UNAUTHENTICATED}: the request has no valid session. */
  Mono<Void> unauthenticated(ServerWebExchange exchange) {
    return write(
        exchange, HttpStatus.UNAUTHORIZED, "Sign in to use this endpoint.", "UNAUTHENTICATED");
  }

  /** {@code 503} with the code {@code SERVICE_UNAVAILABLE}: a dependency (Keycloak) is down. */
  Mono<Void> serviceUnavailable(ServerWebExchange exchange) {
    return write(
        exchange,
        HttpStatus.SERVICE_UNAVAILABLE,
        "The service is temporarily unavailable. Try again shortly.",
        "SERVICE_UNAVAILABLE");
  }

  private Mono<Void> write(
      ServerWebExchange exchange, HttpStatus status, String detail, String code) {
    Map<String, Object> problem = new LinkedHashMap<>();
    problem.put("type", "about:blank");
    problem.put("title", status.getReasonPhrase());
    problem.put("status", status.value());
    problem.put("detail", detail);
    problem.put("instance", exchange.getRequest().getPath().value());
    problem.put("code", code);

    exchange.getResponse().setStatusCode(status);
    exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
    DataBuffer body =
        exchange.getResponse().bufferFactory().wrap(jsonMapper.writeValueAsBytes(problem));
    return exchange.getResponse().writeWith(Mono.just(body));
  }
}
