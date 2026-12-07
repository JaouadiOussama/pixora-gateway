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
 * The part of the login that a browser does on Keycloak's side: opens the authorization URL, fills
 * the login form and returns the callback URL Keycloak redirects to. The gateway's own steps are
 * driven by the tests with {@code WebTestClient}.
 */
final class KeycloakBrowser {

  private static final Pattern FORM_ACTION =
      Pattern.compile("<form[^>]*id=\"kc-form-login\"[^>]*action=\"([^\"]+)\"");

  private final HttpClient http =
      HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

  // Java's CookieManager does not send back the cookies of "localhost", so the jar is kept here.
  private final Map<String, String> cookies = new LinkedHashMap<>();

  /** Signs in on Keycloak and returns the redirect URI, with the code and the state. */
  URI signIn(URI authorizationUri, String username, String password) {
    String loginPage = send(HttpRequest.newBuilder(authorizationUri).GET()).body();
    Matcher form = FORM_ACTION.matcher(loginPage);
    if (!form.find()) {
      throw new IllegalStateException("No login form on the Keycloak page");
    }
    URI action = URI.create(form.group(1).replace("&amp;", "&"));
    String body = "username=" + encode(username) + "&password=" + encode(password);
    HttpResponse<String> redirect =
        send(
            HttpRequest.newBuilder(action)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)));
    return redirect
        .headers()
        .firstValue("Location")
        .map(URI::create)
        .orElseThrow(() -> new IllegalStateException("Keycloak did not redirect after login"));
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
