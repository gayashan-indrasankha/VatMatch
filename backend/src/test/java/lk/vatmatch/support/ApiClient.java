package lk.vatmatch.support;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A real HTTP client for the running server, with the cookies and the CSRF token that a browser
 * would send. Each call is one connection to the database, so two calls at once are two sessions.
 */
public final class ApiClient {

  /** The cookies and the CSRF token of one signed-in user. */
  public record Session(String cookies, String token) {}

  /** The status, the headers and the parsed body of an answer. */
  public record Answer(int status, HttpResponse<String> raw, JsonNode body) {
    public String code() {
      return body.path("code").asString();
    }
  }

  private final HttpClient client = HttpClient.newHttpClient();
  private final int port;
  private final JsonMapper json;

  public ApiClient(int port, JsonMapper json) {
    this.port = port;
    this.json = json;
  }

  public Session signIn(String user, String password) throws Exception {
    HttpResponse<String> info = send("GET", "/api/info", null, null, null, null, null);
    String xsrf = cookie(info, "XSRF-TOKEN");
    HttpResponse<String> login =
        send(
            "POST",
            "/api/login",
            "XSRF-TOKEN=" + xsrf,
            xsrf,
            "application/json",
            null,
            "{\"username\":\"%s\",\"password\":\"%s\"}"
                .formatted(user, password)
                .getBytes(StandardCharsets.UTF_8));
    if (login.statusCode() != 200) {
      throw new AssertionError("Sign-in of " + user + " answered " + login.statusCode());
    }
    return new Session(
        "JSESSIONID=" + cookie(login, "JSESSIONID") + "; XSRF-TOKEN=" + cookie(login, "XSRF-TOKEN"),
        cookie(login, "XSRF-TOKEN"));
  }

  public Answer get(Session session, String path) throws Exception {
    return answer(send("GET", path, session.cookies(), session.token(), null, null, null));
  }

  public Answer approve(Session session, UUID key, int viewedRun, List<Long> ids) throws Exception {
    return postJson(
        session,
        "/api/approvals",
        key.toString(),
        "{\"viewedRun\":%d,\"recordIds\":%s}".formatted(viewedRun, ids));
  }

  public Answer postJson(Session session, String path, String idempotencyKey, String body)
      throws Exception {
    return answer(
        send(
            "POST",
            path,
            session.cookies(),
            session.token(),
            "application/json",
            idempotencyKey,
            body.getBytes(StandardCharsets.UTF_8)));
  }

  /** Uploads one file as a browser does, for a purchase file or for supplier documents. */
  public Answer upload(Session session, String path, String fileName, byte[] content)
      throws Exception {
    String boundary = "----vatmatch" + System.nanoTime();
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    body.write(
        ("--"
                + boundary
                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                + fileName
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n")
            .getBytes(StandardCharsets.UTF_8));
    body.write(content);
    body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
    return answer(
        send(
            "POST",
            path,
            session.cookies(),
            session.token(),
            "multipart/form-data; boundary=" + boundary,
            null,
            body.toByteArray()));
  }

  private Answer answer(HttpResponse<String> raw) {
    String text = raw.body();
    return new Answer(
        raw.statusCode(),
        raw,
        text == null || text.isBlank() ? json.createObjectNode() : json.readTree(text));
  }

  private HttpResponse<String> send(
      String method,
      String path,
      String cookies,
      String token,
      String type,
      String idempotencyKey,
      byte[] body)
      throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .timeout(Duration.ofSeconds(90))
            .method(
                method,
                body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofByteArray(body));
    if (type != null) {
      request.header("Content-Type", type);
    }
    if (cookies != null) {
      request.header("Cookie", cookies);
    }
    if (token != null) {
      request.header("X-XSRF-TOKEN", token);
    }
    if (idempotencyKey != null) {
      request.header("Idempotency-Key", idempotencyKey);
    }
    return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private static String cookie(HttpResponse<?> response, String name) {
    return response.headers().allValues("set-cookie").stream()
        .filter(h -> h.startsWith(name + "="))
        .map(h -> h.substring(name.length() + 1).split(";")[0])
        .reduce((first, second) -> second)
        .orElseThrow(() -> new AssertionError("No cookie " + name));
  }
}
