package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lk.vatmatch.imports.ImportTestBase;
import lk.vatmatch.mail.Mail;
import lk.vatmatch.support.ApiClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;

/**
 * T19: the log never has a password, a TIN, an amount, an email address or the content of a file. A
 * full round of requests is made over real HTTP, with values that are easy to find in the log, and
 * then the whole output of the application, from its start, is searched for each of them. The round
 * includes the requests that fail, because an error is where a program is most likely to print what
 * it was given.
 *
 * <p>The extra property gives this class a Spring context of its own. With a context that an
 * earlier class had started, the capture would have seen nothing at all and the search would have
 * passed because there was nothing to search.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "vatmatch.demo=false",
      "vatmatch.test.own-context=log-content",
      "vatmatch.admin.email=" + LogContentIT.ADMIN_ADDRESS,
      // Nothing listens there, so every email fails.
      "spring.mail.host=localhost",
      "spring.mail.port=1",
      // As on the hosted copies, so that a made-up network address can arrive with a request.
      "server.forward-headers-strategy=native",
      "vatmatch.mail.from=" + LogContentIT.SENDER_ADDRESS
    })
@ExtendWith(OutputCaptureExtension.class)
@Tag("T19")
class LogContentIT extends ImportTestBase {

  static final String ADMIN_ADDRESS = "admin.log.marker@vatmatch.example";
  static final String SENDER_ADDRESS = "sender.log.marker@vatmatch.example";
  private static final String RECIPIENT_ADDRESS = "recipient.log.marker@vatmatch.example";
  private static final String TYPED_ADDRESS = "typed.log.marker@vatmatch.example";

  private static final String PERSON_ADDRESS = "person.log.marker@vatmatch.example";
  private static final String PERSON_PASSWORD = "person-password-marker-3317";
  private static final String NETWORK_ADDRESS = "203.0.113.177";

  @MockitoSpyBean Mail mail;
  @Autowired PasswordEncoder encoder;

  private final HttpClient client = HttpClient.newHttpClient();

  private static final String WRONG_PASSWORD = "wrong-password-marker-7741";
  private static final String PASSWORD_IN_BROKEN_JSON = "broken-json-password-marker-5521";
  private static final String FILE_MARKER = "FILE-CONTENT-MARKER-9393";
  private static final String NOTE_MARKER = "NOTE-MARKER-4711";
  private static final String TIN = "999123456";
  private static final String NET = "7777.77";
  private static final String VAT = "1399.99";

  /** Everything that must never reach the log, as plain text. */
  private static List<String> secrets() {
    List<String> secrets =
        new ArrayList<>(
            List.of(
                WRONG_PASSWORD,
                PASSWORD_IN_BROKEN_JSON,
                PREPARER_PASSWORD,
                APPROVER_PASSWORD,
                FILE_MARKER,
                NOTE_MARKER,
                ADMIN_ADDRESS,
                SENDER_ADDRESS,
                RECIPIENT_ADDRESS,
                TYPED_ADDRESS,
                PERSON_ADDRESS,
                PERSON_PASSWORD,
                NETWORK_ADDRESS,
                TIN,
                NET,
                VAT,
                COMPANY_TIN));
    // Every TIN and amount of the sample purchase file.
    for (String row : sample("purchases.csv").split("\n")) {
      String[] cells = row.split(",");
      if (cells.length == 7 && !cells[0].equals("record_ref")) {
        secrets.add(cells[1]);
        secrets.add(cells[5]);
        secrets.add(cells[6]);
      }
    }
    return secrets;
  }

  @Test
  void keepsPasswordsTinsAmountsAndFileContentOutOfTheLogDuringAFullRound(CapturedOutput output)
      throws Exception {
    ApiClient api = new ApiClient(port, json);

    // Sign-in, right and wrong, and a body that is broken but has a password in it
    ApiClient.Session preparer = api.signIn("preparer", PREPARER_PASSWORD);
    ApiClient.Session approver = api.signIn("approver", APPROVER_PASSWORD);
    assertThat(wrongSignIn(WRONG_PASSWORD)).isEqualTo(401);
    assertThat(brokenSignIn()).isEqualTo(400);
    assertThat(wrongSignIn(TYPED_ADDRESS, WRONG_PASSWORD)).isEqualTo(401);

    // Emails that cannot be sent: nothing listens at the port, and one address is no address.
    mail.send(RECIPIENT_ADDRESS, "A subject", "A text");
    mail.send("broken " + RECIPIENT_ADDRESS, "A subject", "A text");
    await()
        .atMost(Duration.ofSeconds(30))
        .until(() -> lines(output, "An email could not be sent.") == 2);

    List<String> codesAndCookies = signInWithACode();

    // One file with the sample rows and one row of our own, because a second upload of a month
    // would have to confirm the removal of the first.
    String own =
        sample("purchases.csv")
            + "PV-LOG-1,"
            + TIN
            + ",Log Marker Traders,INV-LOG-1,2026-10-05,"
            + NET
            + ","
            + VAT
            + "\n";
    assertThat(
            api.upload(preparer, "/api/months/2026-10/purchases", "purchases.csv", bytes(own))
                .status())
        .isEqualTo(201);
    assertThat(
            api.upload(
                    preparer,
                    "/api/supplier-documents",
                    "supplier-documents.zip",
                    sampleBytes("supplier-documents.zip"))
                .status())
        .isEqualTo(201);
    String brokenCsv =
        HEADER + "PV-X," + TIN + ",n,i,not-a-date," + NET + ",oops " + FILE_MARKER + "\n";
    assertThat(
            api.upload(preparer, "/api/months/2026-10/purchases", "broken.csv", bytes(brokenCsv))
                .status())
        .isBetween(200, 499);
    api.upload(preparer, "/api/months/2026-10/purchases", "garbage.csv", bytes(FILE_MARKER));
    api.upload(preparer, "/api/supplier-documents", "broken.xml", bytes("<a>" + FILE_MARKER));
    api.upload(preparer, "/api/supplier-documents", "broken.zip", bytes(FILE_MARKER));
    api.upload(
        preparer,
        "/api/supplier-documents",
        "doctype.xml",
        bytes("<!DOCTYPE x [<!ENTITY e \"" + FILE_MARKER + "\">]><x>&e;</x>"));

    // Reading, searching, noting
    api.get(preparer, "/api/months");
    api.get(preparer, "/api/months/2026-10/overview");
    api.get(preparer, "/api/months/2026-10/suppliers");
    api.get(preparer, "/api/months/2026-10/records?search=" + TIN);
    api.get(preparer, "/api/months/2026-10/records?search=" + NET);
    new Http(port)
        .send("GET", "/api/months/2026-10/supplier-list.csv", preparer.cookies(), null, null, null);
    api.get(preparer, "/api/imports");
    api.get(preparer, "/api/unrecorded-invoices");
    api.get(preparer, "/api/waiting-credit-notes");
    JsonNode records = api.get(preparer, "/api/months/2026-10/records").body();
    long recordToNote = 0;
    for (JsonNode record : records.path("items")) {
      if (!"MATCHED".equals(record.path("result").asString())) {
        recordToNote = record.path("id").asLong();
      }
      api.get(preparer, "/api/records/" + record.path("id").asLong());
    }
    // A decision that the server knows, so the note is really saved and its text passes the code
    // that writes the note and its history event.
    assertThat(recordToNote).as("the sample month has a record to write a note on").isPositive();
    assertThat(
            api.postJson(
                    preparer,
                    "/api/records/" + recordToNote + "/notes",
                    null,
                    "{\"decision\":\"ASKED_SUPPLIER\",\"note\":\"" + NOTE_MARKER + "\"}")
                .status())
        .isEqualTo(201);
    api.postJson(
        preparer,
        "/api/records/987654321/notes",
        null,
        "{\"decision\":\"ASKED_SUPPLIER\",\"note\":\"" + NOTE_MARKER + "\"}");
    api.postJson(preparer, "/api/records/1/notes", null, "{\"note\":\"" + NOTE_MARKER);

    // Approving: refused for a preparer, refused for a wrong run, and done
    api.approve(preparer, UUID.randomUUID(), 1, List.of(1L));
    JsonNode ids = api.get(approver, "/api/months/2026-10/record-ids").body();
    List<Long> recordIds = new ArrayList<>();
    ids.path("recordIds").forEach(id -> recordIds.add(id.asLong()));
    api.approve(approver, UUID.randomUUID(), ids.path("run").asInt() + 5, recordIds);
    api.approve(approver, UUID.randomUUID(), ids.path("run").asInt(), recordIds);
    api.get(approver, "/api/approvals/changed-later");
    api.get(approver, "/api/history");
    api.get(approver, "/api/record-history");

    // Strange and failing requests
    api.get(preparer, "/api/records/abc");
    api.get(preparer, "/api/months/" + TIN + "/overview");
    api.get(preparer, "/api/nothing?password=" + WRONG_PASSWORD);
    api.postJson(preparer, "/api/logout", null, "{}");

    assertThat(recordIds).as("the round approved something").isNotEmpty();
    String log = output.getAll();
    assertThat(log)
        .as("the application started in this class, and the first request was logged")
        .contains("Started")
        .contains("Initializing Servlet");
    List<String> found = new ArrayList<>();
    for (String secret : secrets()) {
      if (log.contains(secret)) {
        found.add(secret + " at: " + context(log, secret));
      }
    }
    for (String secret : codesAndCookies) {
      // A code is six digits, so it counts only as a whole number.
      if (Pattern.compile("(?<![0-9])" + Pattern.quote(secret) + "(?![0-9])").matcher(log).find()) {
        found.add(secret + " at: " + context(log, secret));
      }
    }
    assertThat(found).as("values that must never be logged").isEmpty();
  }

  /**
   * A person signs in with a code, with a wrong code and a new code on the way. Returns the codes
   * and the values of the cookies, none of which may be in the log.
   */
  private List<String> signInWithACode() throws Exception {
    jdbc.update(
        "INSERT INTO app_user (username, password_hash, display_name, role, email)"
            + " VALUES ('log-person', ?, 'Log Person', 'ADMIN', ?)",
        encoder.encode(PERSON_PASSWORD),
        PERSON_ADDRESS);
    String xsrf = new Http(port).anonymousToken();
    String cookies = "XSRF-TOKEN=" + xsrf;

    assertThat(
            post(
                    "/api/sign-in",
                    cookies,
                    xsrf,
                    "{\"email\":\"%s\",\"password\":\"%s\"}"
                        .formatted(PERSON_ADDRESS, WRONG_PASSWORD))
                .statusCode())
        .isEqualTo(401);
    assertThat(
            post(
                    "/api/sign-in",
                    cookies,
                    xsrf,
                    "{\"email\":\"" + PERSON_ADDRESS + "\",\"password\":\"" + PERSON_PASSWORD)
                .statusCode())
        .isEqualTo(400);
    HttpResponse<String> started =
        post(
            "/api/sign-in",
            cookies,
            xsrf,
            "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(PERSON_ADDRESS, PERSON_PASSWORD));
    assertThat(started.statusCode()).isEqualTo(202);
    String pending = Http.cookie(started, "VATMATCH_SIGN_IN");
    var text = ArgumentCaptor.forClass(String.class);
    verify(mail).send(eq(PERSON_ADDRESS), anyString(), text.capture());
    Matcher digits = Pattern.compile("\\b[0-9]{6}\\b").matcher(text.getValue());
    assertThat(digits.find()).isTrue();
    String code = digits.group();
    String wrong = "%06d".formatted((Integer.parseInt(code) + 1) % 1_000_000);
    cookies = cookies + "; VATMATCH_SIGN_IN=" + pending;

    assertThat(
            post("/api/sign-in/code", cookies, xsrf, "{\"code\":\"" + wrong + "\"}").statusCode())
        .isEqualTo(401);
    assertThat(post("/api/sign-in/code", cookies, xsrf, "{\"code\":\"" + code).statusCode())
        .isEqualTo(400);
    assertThat(post("/api/sign-in/resend", cookies, xsrf, "").statusCode()).isEqualTo(429);
    HttpResponse<String> signedIn =
        post("/api/sign-in/code", cookies, xsrf, "{\"code\":\"" + code + "\"}");
    assertThat(signedIn.statusCode()).isEqualTo(200);
    assertThat(
            jdbc.queryForList(
                "SELECT DISTINCT e.network_address FROM access_event e"
                    + " JOIN app_user u ON u.id = e.user_id WHERE u.username = 'log-person'",
                String.class))
        .as("the address that the proxy added, not one that a client wrote before it")
        .containsExactly(NETWORK_ADDRESS);
    String session = Http.cookie(signedIn, "SESSION");
    return List.of(
        code,
        pending,
        session,
        new String(Base64.getDecoder().decode(session), StandardCharsets.UTF_8),
        xsrf);
  }

  private HttpResponse<String> post(String path, String cookies, String xsrf, String body)
      throws Exception {
    return client.send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Content-Type", "application/json")
            .header("Cookie", cookies)
            .header("X-XSRF-TOKEN", xsrf)
            .header("X-Forwarded-For", "198.18.0.9, " + NETWORK_ADDRESS)
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void theSearchFindsAValueThatIsInTheLog(CapturedOutput output) {
    System.out.println("a line with " + NOTE_MARKER);

    assertThat(output.getAll()).contains(NOTE_MARKER);
  }

  private static String context(String log, String secret) {
    int at = log.indexOf(secret);
    return log.substring(Math.max(0, at - 120), Math.min(log.length(), at + secret.length() + 60))
        .replace('\n', ' ');
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  private static long lines(CapturedOutput output, String text) {
    return output.getAll().lines().filter(line -> line.contains(text)).count();
  }

  @AfterEach
  void removeTheInvitedAdministrator() {
    // The database is shared with other tests.
    jdbc.update("DELETE FROM pending_sign_in");
    jdbc.update("DELETE FROM attempt_count");
    jdbc.update("DELETE FROM access_event");
    jdbc.update("DELETE FROM app_user WHERE email = ?", PERSON_ADDRESS);
    jdbc.update("DELETE FROM app_user WHERE email = ?", ADMIN_ADDRESS);
  }

  private int wrongSignIn(String password) throws Exception {
    return wrongSignIn("preparer", password);
  }

  private int wrongSignIn(String username, String password) throws Exception {
    Http http = new Http(port);
    String xsrf = http.anonymousToken();
    return http.json(
            "POST",
            "/api/login",
            new Http.Who("XSRF-TOKEN=" + xsrf, xsrf),
            "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, password))
        .statusCode();
  }

  private int brokenSignIn() throws Exception {
    Http http = new Http(port);
    String xsrf = http.anonymousToken();
    return http.json(
            "POST",
            "/api/login",
            new Http.Who("XSRF-TOKEN=" + xsrf, xsrf),
            "{\"username\":\"preparer\",\"password\":\"" + PASSWORD_IN_BROKEN_JSON)
        .statusCode();
  }
}
