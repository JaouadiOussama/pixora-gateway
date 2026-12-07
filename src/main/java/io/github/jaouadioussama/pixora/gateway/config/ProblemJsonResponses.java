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
    Map<String, Object> problem = new LinkedHashMap<>();
    problem.put("type", "about:blank");
    problem.put("title", "Unauthorized");
    problem.put("status", HttpStatus.UNAUTHORIZED.value());
    problem.put("detail", "Sign in to use this endpoint.");
    problem.put("instance", exchange.getRequest().getPath().value());
    problem.put("code", "UNAUTHENTICATED");

    exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
    exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
    DataBuffer body =
        exchange.getResponse().bufferFactory().wrap(jsonMapper.writeValueAsBytes(problem));
    return exchange.getResponse().writeWith(Mono.just(body));
  }
}
