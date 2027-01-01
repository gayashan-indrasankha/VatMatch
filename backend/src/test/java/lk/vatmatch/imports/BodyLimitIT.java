package lk.vatmatch.imports;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import lk.vatmatch.support.ApiClient;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * T8: a body that is not an upload is read up to 262,144 bytes, however it says its length or what
 * it is. Past that the server stops reading and answers 413 TOO_LARGE.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "vatmatch.demo=false")
@Tag("T8")
class BodyLimitIT extends ImportTestBase {

  private static final int LIMIT = 262_144;

  private final HttpClient client = HttpClient.newHttpClient();

  /** A valid sign-in body of exactly this many bytes. The spaces come first, so all are read. */
  private static byte[] loginBody(int size, String user) {
    String json = "{\"username\":\"" + user + "\",\"password\":\"wrong\"}";
    return ("{" + " ".repeat(size - json.length()) + json.substring(1))
        .getBytes(StandardCharsets.UTF_8);
  }

  private HttpResponse<String> postLogin(HttpRequest.BodyPublisher body, String contentType)
      throws Exception {
    String xsrf =
        client
            .send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/info"))
                    .build(),
                HttpResponse.BodyHandlers.ofString())
            .headers()
            .allValues("set-cookie")
            .stream()
            .filter(h -> h.startsWith("XSRF-TOKEN="))
            .map(h -> h.substring("XSRF-TOKEN=".length()).split(";")[0])
            .findFirst()
            .orElseThrow();
    return client.send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/login"))
            .header("Cookie", "XSRF-TOKEN=" + xsrf)
            .header("X-XSRF-TOKEN", xsrf)
            .header("Content-Type", contentType)
            .POST(body)
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void readsABodyOfExactlyTheLimit() throws Exception {
    var answer =
        postLogin(
            HttpRequest.BodyPublishers.ofByteArray(loginBody(LIMIT, "nobody")), "application/json");

    assertThat(answer.statusCode()).isEqualTo(401);
  }

  @Test
  void refusesABodyOneByteOverTheLimit() throws Exception {
    var answer =
        postLogin(
            HttpRequest.BodyPublishers.ofByteArray(loginBody(LIMIT + 1, "nobody")),
            "application/json");

    assertThat(answer.statusCode()).isEqualTo(413);
    assertThat(answer.body()).contains("\"code\":\"TOO_LARGE\"");
    assertThat(answer.headers().firstValue("Content-Type").orElse(""))
        .startsWith("application/problem+json");
  }

  @Test
  void stopsAChunkedBodyThatDoesNotSayItsLengthAndIsFarOverTheLimit() throws Exception {
    byte[] body = loginBody(LIMIT * 8, "nobody");

    var answer =
        postLogin(
            HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body)),
            "application/json");

    assertThat(answer.statusCode()).isEqualTo(413);
    assertThat(answer.body()).contains("\"code\":\"TOO_LARGE\"");
  }

  @Test
  void countsAChunkedBodyJustOverTheLimit() throws Exception {
    byte[] body = loginBody(LIMIT + 1, "nobody");

    var answer =
        postLogin(
            HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body)),
            "application/json");

    assertThat(answer.statusCode()).isEqualTo(413);
  }

  @Test
  void refusesALargeBodyWhateverItsContentType() throws Exception {
    byte[] body = loginBody(LIMIT + 1, "nobody");

    var answer =
        postLogin(HttpRequest.BodyPublishers.ofByteArray(body), "application/octet-stream");

    assertThat(answer.statusCode()).isEqualTo(413);
  }

  @Test
  void refusesAChunkedFormBodyOfOneMegabyteAtAnAddressThatIsNotAnUpload() throws Exception {
    byte[] form =
        ("username=nobody&password=" + "x".repeat(1_000_000)).getBytes(StandardCharsets.UTF_8);

    var answer =
        postLogin(
            HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(form)),
            "application/x-www-form-urlencoded");

    assertThat(answer.statusCode()).isEqualTo(413);
    assertThat(answer.body()).contains("\"code\":\"TOO_LARGE\"");
  }

  /** No session and no X-XSRF-TOKEN header, so the CSRF check looks for the token in the form. */
  @Test
  void holdsAFormBodyToTheLimitAtTheUploadAddressesBecauseAFormIsNotAnUpload() throws Exception {
    byte[] form = ("note=" + "x".repeat(1_000_000)).getBytes(StandardCharsets.UTF_8);

    for (String path : List.of("/api/supplier-documents", "/api/months/2026-10/purchases")) {
      var answer =
          client.send(
              HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                  .header("Content-Type", "application/x-www-form-urlencoded")
                  .POST(
                      HttpRequest.BodyPublishers.ofInputStream(
                          () -> new ByteArrayInputStream(form)))
                  .build(),
              HttpResponse.BodyHandlers.ofString());

      assertThat(answer.statusCode()).as(path).isEqualTo(413);
      assertThat(answer.body()).contains("\"code\":\"TOO_LARGE\"");
    }
  }

  @Test
  void doesNotRefuseARequestThatOnlyNamesAFormTypeAndHasNoBody() throws Exception {
    for (String type :
        List.of("application/x-www-form-urlencoded", "multipart/form-data; boundary=x")) {
      var answer =
          client.send(
              HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/info"))
                  .header("Content-Type", type)
                  .build(),
              HttpResponse.BodyHandlers.ofString());

      assertThat(answer.statusCode()).as(type).isEqualTo(200);
    }
  }

  @Test
  void refusesAMultipartBodyOverTheLimitAtAnAddressThatIsNotAnUpload() throws Exception {
    String boundary = "----limit";
    byte[] part =
        ("--"
                + boundary
                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.txt\""
                + "\r\n\r\n"
                + "x".repeat(300_000)
                + "\r\n--"
                + boundary
                + "--\r\n")
            .getBytes(StandardCharsets.UTF_8);

    var answer =
        postLogin(
            HttpRequest.BodyPublishers.ofByteArray(part),
            "multipart/form-data; boundary=" + boundary);

    assertThat(answer.statusCode()).isEqualTo(413);
  }

  @Test
  void refusesAChunkedMultipartBodyAtAnAddressThatIsNotAnUpload() throws Exception {
    String boundary = "----limit";
    byte[] part =
        ("--"
                + boundary
                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.txt\""
                + "\r\n\r\n"
                + "x".repeat(1_000)
                + "\r\n--"
                + boundary
                + "--\r\n")
            .getBytes(StandardCharsets.UTF_8);

    var answer =
        postLogin(
            HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(part)),
            "multipart/form-data; boundary=" + boundary);

    // The length is not known, so it cannot be held to the limit before Tomcat reads it. The
    // body is small, so the answer must not say that it is too large.
    assertThat(answer.statusCode()).isEqualTo(413);
    assertThat(answer.body())
        .contains("\"code\":\"TOO_LARGE\"")
        .contains("does not say its length")
        .doesNotContain("larger than");
  }

  @Test
  void stillTakesSignInNotesApprovalsOfFiveThousandRecordsAndUploads() throws Exception {
    var api = new ApiClient(port, json);
    var approver = api.signIn("approver", APPROVER_PASSWORD);
    var preparer = signInAsPreparer();

    // 5,000 record ids are about 40 KB of JSON. They do not exist, so the answer is 409, not 413.
    List<Long> ids = java.util.stream.LongStream.rangeClosed(1, 5_000).boxed().toList();
    jdbc.update("UPDATE company SET current_run = 1");
    var approval = api.approve(approver, UUID.randomUUID(), 1, ids);
    assertThat(approval.status()).as(approval.raw().body()).isEqualTo(409);

    var note =
        api.postJson(
            new ApiClient.Session(preparer.cookies(), preparer.token()),
            "/api/records/987654/notes",
            null,
            "{\"decision\":\"NO_ACTION\"}");
    assertThat(note.status()).isEqualTo(404);

    // A file of 5,000 rows is about 330 KB, over the limit for other bodies, and is still read.
    var csv = new StringBuilder(HEADER);
    for (int i = 1; i <= 5_000; i++) {
      csv.append("BL-%d,999100001,Lanka Traders,INV-%d,2026-10-05,100.00,18.00\n".formatted(i, i));
    }
    assertThat(csv.length()).isGreaterThan(LIMIT);
    assertThat(upload(preparer, "2026-10", csv.toString(), null).status()).isEqualTo(201);
  }
}
