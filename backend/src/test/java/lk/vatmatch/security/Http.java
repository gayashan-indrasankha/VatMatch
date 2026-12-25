package lk.vatmatch.security;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Plain HTTP calls to the running server with exactly the cookies and headers that a test names, so
 * that an attack can leave out or change what the screens always send.
 */
final class Http {

  private final HttpClient client = HttpClient.newHttpClient();
  private final int port;

  Http(int port) {
    this.port = port;
  }

  /** What a signed-in browser holds. */
  record Who(String cookies, String token) {}

  HttpResponse<String> send(
      String method, String path, String cookies, String token, String type, byte[] body)
      throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .timeout(Duration.ofSeconds(60))
            .method(
                method,
                body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofByteArray(body));
    if (type != null) {
      request.header("Content-Type", type);
    }
    if (cookies != null && !cookies.isEmpty()) {
      request.header("Cookie", cookies);
    }
    if (token != null) {
      request.header("X-XSRF-TOKEN", token);
    }
    return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  HttpResponse<String> json(String method, String path, Who who, String body) throws Exception {
    return send(
        method,
        path,
        who == null ? null : who.cookies(),
        who == null ? null : who.token(),
        "application/json",
        body.getBytes(StandardCharsets.UTF_8));
  }

  /** The XSRF cookie value that the server hands out to anybody who asks. */
  String anonymousToken() throws Exception {
    return cookie(send("GET", "/api/info", null, null, null, null), "XSRF-TOKEN");
  }

  Who signIn(String user, String password) throws Exception {
    String xsrf = anonymousToken();
    HttpResponse<String> login =
        json(
            "POST",
            "/api/login",
            new Who("XSRF-TOKEN=" + xsrf, xsrf),
            "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(user, password));
    if (login.statusCode() != 200) {
      throw new AssertionError("Sign-in of " + user + " answered " + login.statusCode());
    }
    String token = cookie(login, "XSRF-TOKEN");
    return new Who("JSESSIONID=" + cookie(login, "JSESSIONID") + "; XSRF-TOKEN=" + token, token);
  }

  static String cookie(HttpResponse<?> response, String name) {
    return response.headers().allValues("set-cookie").stream()
        .filter(h -> h.startsWith(name + "="))
        .map(h -> h.substring(name.length() + 1).split(";")[0])
        .reduce((first, second) -> second)
        .orElseThrow(() -> new AssertionError("No cookie " + name));
  }
}
