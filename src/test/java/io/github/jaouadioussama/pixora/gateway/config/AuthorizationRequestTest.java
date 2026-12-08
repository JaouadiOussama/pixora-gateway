package io.github.jaouadioussama.pixora.gateway.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.web.server.ResponseStatusException;
import reactor.test.StepVerifier;

class AuthorizationRequestTest {

  private final PixoraAuthorizationRequestResolver resolver =
      new PixoraAuthorizationRequestResolver(
          new InMemoryReactiveClientRegistrationRepository(keycloak()));

  @Test
  void shouldAskKeycloakForThePasswordEveryTime() {
    var exchange =
        MockServerWebExchange.from(MockServerHttpRequest.get("/oauth2/authorization/keycloak"));

    StepVerifier.create(resolver.resolve(exchange))
        .assertNext(request -> {
          assertThat(request.getAdditionalParameters()).containsEntry("prompt", "login");
          assertThat(request.getAuthorizationRequestUri()).contains("prompt=login");
        })
        .verifyComplete();
  }

  @Test
  void shouldKeepPkceAndStateOnTheAuthorizationRequest() {
    var exchange =
        MockServerWebExchange.from(MockServerHttpRequest.get("/oauth2/authorization/keycloak"));

    StepVerifier.create(resolver.resolve(exchange))
        .assertNext(request ->
            assertThat(request.getAuthorizationRequestUri())
                .contains("code_challenge_method=S256")
                .contains("state="))
        .verifyComplete();
  }

  @Test
  void shouldIgnoreRequestsThatAreNotAnAuthorizationRequest() {
    var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/somewhere-else"));

    StepVerifier.create(resolver.resolve(exchange)).verifyComplete();
  }

  @Test
  void shouldAskKeycloakToOpenTheRegistrationForm() {
    var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/oauth2/signup/keycloak"));

    StepVerifier.create(resolver.resolve(exchange))
        .assertNext(request -> {
          assertThat(request.getAdditionalParameters()).containsEntry("prompt", "create");
          assertThat(request.getAuthorizationRequestUri())
              .contains("prompt=create")
              .doesNotContain("prompt=login");
          assertThat(request.getRedirectUri()).endsWith("/login/oauth2/code/keycloak");
        })
        .verifyComplete();
  }

  @Test
  void shouldKeepPkceStateAndNonceOnTheSignUpRequest() {
    var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/oauth2/signup/keycloak"));

    StepVerifier.create(resolver.resolve(exchange))
        .assertNext(request ->
            assertThat(request.getAuthorizationRequestUri())
                .contains("client_id=pixora-bff")
                .contains("code_challenge_method=S256")
                .contains("state=")
                .contains("nonce="))
        .verifyComplete();
  }

  @Test
  void shouldNotLetTheBrowserChooseThePromptValue() {
    for (var path : new String[] {"/oauth2/signup/keycloak", "/oauth2/authorization/keycloak"}) {
      var exchange = MockServerWebExchange.from(MockServerHttpRequest.get(path + "?prompt=none"));
      String expected = path.contains("signup") ? "create" : "login";

      StepVerifier.create(resolver.resolve(exchange))
          .assertNext(request ->
              assertThat(request.getAdditionalParameters()).containsEntry("prompt", expected))
          .verifyComplete();
    }
  }

  @Test
  void shouldRejectAnUnknownRegistrationOnTheSignUpPathAsOnLogin() {
    var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/oauth2/signup/other"));

    StepVerifier.create(resolver.resolve(exchange))
        .expectErrorSatisfies(error ->
            assertThat(error)
                .isInstanceOfSatisfying(
                    ResponseStatusException.class,
                    status -> assertThat(status.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST)))
        .verify();
  }

  private static ClientRegistration keycloak() {
    return ClientRegistration.withRegistrationId("keycloak")
        .clientId("pixora-bff")
        .clientSecret("not-a-real-secret")
        .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
        .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
        .scope("openid")
        .authorizationUri("http://keycloak.test/realms/pixora/protocol/openid-connect/auth")
        .tokenUri("http://keycloak.test/realms/pixora/protocol/openid-connect/token")
        .jwkSetUri("http://keycloak.test/realms/pixora/protocol/openid-connect/certs")
        .build();
  }
}
