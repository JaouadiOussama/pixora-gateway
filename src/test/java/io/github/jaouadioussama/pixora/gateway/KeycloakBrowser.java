package io.github.jaouadioussama.pixora.gateway;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The part of the login and the sign-up that a browser does on Keycloak's side: opens the
 * authorization URL, fills the login or the registration form and returns the callback URL Keycloak
 * redirects to. The gateway's own steps are driven by the tests with {@code WebTestClient}.
 */
final class KeycloakBrowser {

  private static final String LOGIN_FORM = "kc-form-login";
  private static final String REGISTER_FORM = "kc-register-form";

  private final HttpClient http =
      HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

  // Java's CookieManager does not send back the cookies of "localhost", so the jar is kept here.
  private final Map<String, String> cookies = new LinkedHashMap<>();

  /** Signs in on Keycloak and returns the redirect URI, with the code and the state. */
  URI signIn(URI authorizationUri, String username, String password) {
    return submit(open(authorizationUri), LOGIN_FORM, "username", username, "password", password);
  }

  /** Opens the authorization URI and returns the page Keycloak shows. */
  String open(URI authorizationUri) {
    return send(HttpRequest.newBuilder(authorizationUri).GET()).body();
  }

  /** Calls Keycloak's end-session endpoint and returns where Keycloak sends the browser next. */
  URI endSession(URI endSessionUri) {
    return send(HttpRequest.newBuilder(endSessionUri).GET())
        .headers()
        .firstValue("Location")
        .map(URI::create)
        .orElseThrow(() -> new IllegalStateException("Keycloak did not redirect after logout"));
  }

  /** Fills the registration form and returns the redirect URI, with the code and the state. */
  URI signUp(URI authorizationUri, String username, String email, String password) {
    return submit(
        open(authorizationUri),
        REGISTER_FORM,
        "username",
        username,
        "email",
        email,
        "password",
        password,
        "password-confirm",
        password);
  }

  private URI submit(String page, String formId, String... fields) {
    Matcher form =
        Pattern.compile("<form[^>]*id=\"" + formId + "\"[^>]*action=\"([^\"]+)\"").matcher(page);
    if (!form.find()) {
      throw new IllegalStateException("No " + formId + " form on the Keycloak page");
    }
    URI action = URI.create(form.group(1).replace("&amp;", "&"));
    StringBuilder body = new StringBuilder();
    for (int i = 0; i < fields.length; i += 2) {
      body.append(i == 0 ? "" : "&").append(fields[i]).append('=').append(encode(fields[i + 1]));
    }
    HttpResponse<String> redirect =
        send(
            HttpRequest.newBuilder(action)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString())));
    return redirect
        .headers()
        .firstValue("Location")
        .map(URI::create)
        .orElseThrow(() -> new IllegalStateException("Keycloak did not redirect after the form"));
  }

  private HttpResponse<String> send(HttpRequest.Builder request) {
    if (!cookies.isEmpty()) {
      request.header(
          "Cookie",
          cookies.entrySet().stream()
              .map(cookie -> cookie.getKey() + "=" + cookie.getValue())
              .collect(Collectors.joining("; ")));
    }
    try {
      HttpResponse<String> response = http.send(request.build(), BodyHandlers.ofString());
      response
          .headers()
          .allValues("Set-Cookie")
          .forEach(header -> {
            String pair =
                header.substring(
                    0, header.indexOf(';') < 0 ? header.length() : header.indexOf(';'));
            int equals = pair.indexOf('=');
            cookies.put(pair.substring(0, equals), pair.substring(equals + 1));
          });
      return response;
    } catch (IOException e) {
      throw new IllegalStateException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }
}
