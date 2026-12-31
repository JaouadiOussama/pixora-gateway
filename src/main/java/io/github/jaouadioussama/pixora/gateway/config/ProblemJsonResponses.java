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
public final class ProblemJsonResponses {

  private static final String ABOUT_BLANK = "about:blank";
  private static final String CSRF_TOKEN_INVALID_TYPE =
      "https://github.com/JaouadiOussama/pixora/blob/main/contracts/problem-types.md#csrf-token-invalid";

  private final JsonMapper jsonMapper;

  public ProblemJsonResponses(JsonMapper jsonMapper) {
    this.jsonMapper = jsonMapper;
  }

  /** {@code 401} with the code {@code UNAUTHENTICATED}: the request has no valid session. */
  Mono<Void> unauthenticated(ServerWebExchange exchange) {
    return write(
        exchange, HttpStatus.UNAUTHORIZED, "Sign in to use this endpoint.", "UNAUTHENTICATED");
  }

  /** {@code 404} with the code {@code NOT_FOUND}: there is nothing to serve at this path. */
  public Mono<Void> notFound(ServerWebExchange exchange) {
    return write(exchange, HttpStatus.NOT_FOUND, "Nothing was found here.", "NOT_FOUND");
  }

  /** {@code 413} with the code {@code CONTENT_TOO_LARGE}: the request body is over the limit. */
  Mono<Void> contentTooLarge(ServerWebExchange exchange) {
    return write(
        exchange,
        HttpStatus.CONTENT_TOO_LARGE,
        "The body can be at most 32 KB.",
        "CONTENT_TOO_LARGE");
  }

  /**
   * {@code 503} with the code {@code SERVICE_UNAVAILABLE}: a dependency (Keycloak, object storage)
   * is down.
   */
  public Mono<Void> serviceUnavailable(ServerWebExchange exchange) {
    return write(
        exchange,
        HttpStatus.SERVICE_UNAVAILABLE,
        "The service is temporarily unavailable. Try again shortly.",
        "SERVICE_UNAVAILABLE");
  }

  /**
   * {@code 403} with the code {@code CSRF_TOKEN_INVALID}: a write on {@code /api/**} has no valid
   * {@code X-XSRF-TOKEN} header (contracts/problem-types.md).
   */
  Mono<Void> csrfTokenInvalid(ServerWebExchange exchange) {
    return write(
        exchange,
        HttpStatus.FORBIDDEN,
        CSRF_TOKEN_INVALID_TYPE,
        "CSRF token missing or invalid",
        "The X-XSRF-TOKEN header is missing or doesn't match the XSRF-TOKEN cookie.",
        "CSRF_TOKEN_INVALID");
  }

  private Mono<Void> write(
      ServerWebExchange exchange, HttpStatus status, String detail, String code) {
    return write(exchange, status, ABOUT_BLANK, status.getReasonPhrase(), detail, code);
  }

  private Mono<Void> write(
      ServerWebExchange exchange,
      HttpStatus status,
      String type,
      String title,
      String detail,
      String code) {
    Map<String, Object> problem = new LinkedHashMap<>();
    problem.put("type", type);
    problem.put("title", title);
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
