package lk.vatmatch.history;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import lk.vatmatch.DatabaseTestBase;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * A real server, because MockMvc does not decode an address the way the container does. The role
 * rules compare the decoded path, so a refusal at an encoded address must be written as well.
 */
@SpringBootTest(
    properties = "vatmatch.demo=false",
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Tag("R18")
class HistoryOverHttpIT extends DatabaseTestBase {

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;

  private final HttpClient client = HttpClient.newHttpClient();

  /** The status, the headers and the cookie header of one signed-in client. */
  private record Signed(String cookies, String token) {}

  private Signed signIn(String user, String password) throws Exception {
    HttpResponse<String> info = send("GET", "/api/info", null, null, null);
    String xsrf = cookie(info, "XSRF-TOKEN");
    HttpResponse<String> login =
        send(
            "POST",
            "/api/login",
            "XSRF-TOKEN=" + xsrf,
            xsrf,
            "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(user, password));
    assertThat(login.statusCode()).isEqualTo(200);
    // Sign-in replaces both cookies, and the session cookie is Secure so a client over http would
    // not return it by itself.
    return new Signed(
        "JSESSIONID=" + cookie(login, "JSESSIONID") + "; XSRF-TOKEN=" + cookie(login, "XSRF-TOKEN"),
        cookie(login, "XSRF-TOKEN"));
  }

  private static String cookie(HttpResponse<?> response, String name) {
    return response.headers().allValues("set-cookie").stream()
        .filter(h -> h.startsWith(name + "="))
        .map(h -> h.substring(name.length() + 1).split(";")[0])
        .reduce((first, second) -> second)
        .orElseThrow(() -> new AssertionError("No cookie " + name));
  }

  private HttpResponse<String> send(
      String method, String rawPath, String cookies, String token, String body) throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + rawPath))
            .method(
                method,
                body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body))
            .header("Content-Type", "application/json");
    if (cookies != null) {
      request.header("Cookie", cookies);
    }
    if (token != null) {
      request.header("X-XSRF-TOKEN", token);
    }
    return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private long events() {
    return jdbc.queryForObject("SELECT count(*) FROM audit_event", Long.class);
  }

  private Map<String, Object> newest() {
    return jdbc.queryForMap(
        "SELECT actor, action, details->>'month' AS month, details->>'code' AS code"
            + " FROM audit_event ORDER BY id DESC LIMIT 1");
  }

  private void assertRefusedAndWritten(
      String user, String password, String rawPath, String action, String month) throws Exception {
    Signed signed = signIn(user, password);
    long before = events();

    HttpResponse<String> answer = send("POST", rawPath, signed.cookies(), signed.token(), "{}");

    assertThat(answer.statusCode()).as(rawPath).isEqualTo(403);
    assertThat(events()).as(rawPath).isEqualTo(before + 1);
    Map<String, Object> row = newest();
    assertThat(row.get("actor")).isEqualTo(user);
    assertThat(row.get("action")).isEqualTo(action);
    assertThat(row.get("code")).isEqualTo("WRONG_ROLE");
    assertThat(row.get("month")).as(rawPath).isEqualTo(month);
  }

  @Test
  void writesTheRefusalAlsoWhenTheAddressIsEncoded() throws Exception {
    for (String path : List.of("/api/approvals", "/api/approval%73", "/api/%61pprovals")) {
      assertRefusedAndWritten("preparer", PREPARER_PASSWORD, path, "APPROVAL_REFUSED", null);
    }
    assertRefusedAndWritten(
        "approver", APPROVER_PASSWORD, "/api/supplier%2Ddocuments", "IMPORT_REFUSED", null);
    assertRefusedAndWritten(
        "approver",
        APPROVER_PASSWORD,
        "/api/months/2026%2D10/purchases",
        "IMPORT_REFUSED",
        "2026-10");
  }

  @Test
  void writesTheRefusalWithoutAMonthThatIsNotAMonth() throws Exception {
    assertRefusedAndWritten(
        "approver", APPROVER_PASSWORD, "/api/months/abc/purchases", "IMPORT_REFUSED", null);
    assertRefusedAndWritten(
        "approver", APPROVER_PASSWORD, "/api/months/2026-13/purchases", "IMPORT_REFUSED", null);
  }

  @Test
  void keepsTheSecurityHeadersOnARefusalThatWroteAnEvent() throws Exception {
    Signed signed = signIn("preparer", PREPARER_PASSWORD);

    HttpResponse<String> answer =
        send("POST", "/api/approvals", signed.cookies(), signed.token(), "{}");

    assertThat(answer.statusCode()).isEqualTo(403);
    assertThat(answer.headers().firstValue("Content-Security-Policy")).isPresent();
    assertThat(answer.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
    assertThat(answer.headers().firstValue("Referrer-Policy")).hasValue("same-origin");
  }
}
