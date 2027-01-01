package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.regex.Pattern;
import lk.vatmatch.DatabaseTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * The table in docs/security.md "Who may do what", row by row, as nobody, as a preparer, as an
 * approver and as an administrator. "Yes" means any answer that is not 401 or 403: a later task
 * decides what the endpoint does, and until then it may answer 404. A refusal must be exactly 401
 * or 403.
 *
 * <p>Demo mode is on, so the endpoints of the demo are mapped and checked as well. In demo mode
 * only the two demo accounts can sign in. That is enough, because the access rules do not depend on
 * the mode: a role is a role, whichever account holds it.
 *
 * <p>T13: the table is also compared with the endpoints that Spring has mapped. An endpoint that
 * somebody adds without a row here fails {@link #everyEndpointOfTheCodeIsInTheTable()}, and the
 * rows then show what the rules must do for it.
 */
@SpringBootTest(properties = "vatmatch.demo=true")
@AutoConfigureMockMvc
class RoleMatrixIT extends DatabaseTestBase {

  /** What a kind of user gets. YES is "not refused". */
  private static final int YES = 0;

  private record Row(
      HttpMethod method, String path, int nobody, int preparer, int approver, int administrator) {}

  private static final List<Row> TABLE = rows();

  private static List<Row> rows() {
    List<Row> rows = new ArrayList<>();
    // Open to everybody. POST /api/login with an empty body is a 400 and not a refusal.
    for (String path :
        List.of(
            "/api/info",
            "/sign-in",
            "/months/2026-10",
            "/actuator/health",
            "/actuator/health/liveness",
            "/v3/api-docs",
            "/v3/api-docs.yaml",
            "/v3/api-docs/swagger-config",
            "/swagger-ui.html",
            "/swagger-ui/index.html")) {
      rows.add(new Row(HttpMethod.GET, path, YES, YES, YES, YES));
    }
    for (String path :
        List.of("/api/login", "/api/sign-in", "/api/sign-in/code", "/api/sign-in/resend")) {
      rows.add(new Row(HttpMethod.POST, path, YES, YES, YES, YES));
    }
    // Every signed-in person
    rows.add(new Row(HttpMethod.POST, "/api/logout", 401, YES, YES, YES));
    for (String path :
        List.of(
            "/api/me",
            "/api/history",
            "/api/record-history",
            "/api/months",
            "/api/months/2026-10/overview",
            "/api/months/2026-10/suppliers",
            "/api/months/2026-10/records",
            "/api/months/2026-10/supplier-list",
            "/api/months/2026-10/supplier-list.csv",
            "/api/records/1",
            "/api/imports",
            "/api/imports/1/problems",
            "/api/unrecorded-invoices",
            "/api/waiting-credit-notes",
            "/api/approvals/changed-later",
            "/api/demo/samples",
            "/api/demo/samples/some-file")) {
      rows.add(new Row(HttpMethod.GET, path, 401, YES, YES, YES));
    }
    // The two roles of the work, not the administrator
    rows.add(new Row(HttpMethod.POST, "/api/demo/reset", 401, YES, YES, 403));
    // Approver only
    rows.add(new Row(HttpMethod.GET, "/api/months/2026-10/record-ids", 401, 403, YES, 403));
    rows.add(new Row(HttpMethod.POST, "/api/approvals", 401, 403, YES, 403));
    // Preparer only
    rows.add(new Row(HttpMethod.POST, "/api/months/2026-10/purchases", 401, YES, 403, 403));
    rows.add(new Row(HttpMethod.POST, "/api/supplier-documents", 401, YES, 403, 403));
    rows.add(new Row(HttpMethod.POST, "/api/records/1/notes", 401, YES, 403, 403));
    // Anything else below /api or /actuator
    rows.add(new Row(HttpMethod.GET, "/api/anything-else", 401, 403, 403, 403));
    rows.add(new Row(HttpMethod.POST, "/api/anything-else", 401, 403, 403, 403));
    rows.add(new Row(HttpMethod.DELETE, "/api/me", 401, 403, 403, 403));
    rows.add(new Row(HttpMethod.PUT, "/api/approvals", 401, 403, 403, 403));
    rows.add(new Row(HttpMethod.GET, "/actuator/env", 401, 403, 403, 403));
    rows.add(new Row(HttpMethod.GET, "/actuator", 401, 403, 403, 403));
    return rows;
  }

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired JdbcIndexedSessionRepository sessions;

  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  RequestMappingHandlerMapping mappings;

  /** Pages of the screens and the container's own error address are not endpoints of the API. */
  private static final List<String> NOT_ENDPOINTS = List.of("/error");

  @Test
  @Tag("T13")
  void everyEndpointOfTheCodeIsInTheTable() {
    List<String> missing = new ArrayList<>();
    for (RequestMappingInfo info : mappings.getHandlerMethods().keySet()) {
      var methods = info.getMethodsCondition().getMethods();
      var patterns = info.getPathPatternsCondition().getPatternValues();
      for (String pattern : patterns) {
        if (NOT_ENDPOINTS.contains(pattern)) {
          continue;
        }
        if (methods.isEmpty()) {
          missing.add("ANY " + pattern + " (name the method in the mapping)");
          continue;
        }
        for (var method : methods) {
          if (!isInTheTable(method.name(), pattern)) {
            missing.add(method + " " + pattern);
          }
        }
      }
    }
    assertThat(missing)
        .as("endpoints without a row in docs/security.md and in TABLE of this test")
        .isEmpty();
  }

  private static final Path SECURITY_DOCUMENT = Path.of("..", "docs", "security.md");

  /** The section "Who may do what" of docs/security.md. */
  private static String documentTable() throws IOException {
    String text = Files.readString(SECURITY_DOCUMENT);
    int start = text.indexOf("## Who may do what");
    int end = text.indexOf("\n## ", start + 5);
    return text.substring(start, end < 0 ? text.length() : end);
  }

  /** One line of the document's table: the endpoints it names and the four answers. */
  private record DocRow(
      String endpoints, int nobody, int preparer, int approver, int administrator) {}

  private static final String CATCH_ALL = "Anything else below";

  /** The lines of the table in the text. "Yes, or 404 ..." counts as Yes. */
  private static List<DocRow> parse(String document) {
    List<DocRow> rows = new ArrayList<>();
    for (String line : document.split("\\R")) {
      if (!line.startsWith("| ")) {
        continue;
      }
      String[] cells = line.substring(1, line.length() - 1).split("\\|");
      if (cells.length != 5 || cells[0].trim().equals("Endpoint") || cells[0].startsWith("---")) {
        continue;
      }
      rows.add(
          new DocRow(
              cells[0].trim(),
              answer(cells[1]),
              answer(cells[2]),
              answer(cells[3]),
              answer(cells[4])));
    }
    return rows;
  }

  private static int answer(String cell) {
    String text = cell.trim();
    if (text.startsWith("Yes")) {
      return YES;
    }
    return Integer.parseInt(text);
  }

  /** Whether the endpoints cell of the document names this row, not counting the catch-all. */
  private static boolean isNamed(String cell, Row row) {
    String path =
        row.path()
            .replace("/2026-10", "/{month}")
            .replace("/samples/some-file", "/samples/{name}")
            .replaceAll("/\\d+(?=/|$)", "/{id}");
    if (!path.startsWith("/api/")) {
      // The screens, the actuator's health and the library pages are named by a pattern.
      String key =
          path.startsWith("/actuator/health")
              ? "`/actuator/health/**`"
              : path.equals("/v3/api-docs.yaml")
                  ? "`/v3/api-docs.yaml`"
                  : path.startsWith("/v3/api-docs")
                      ? "`/v3/api-docs/**`"
                      : path.equals("/swagger-ui.html")
                          ? "`/swagger-ui.html`"
                          : path.startsWith("/swagger-ui/")
                              ? "`/swagger-ui/**`"
                              : path.equals("/sign-in") || path.startsWith("/months/")
                                  ? "the screens"
                                  : null;
      return key != null && cell.contains(key);
    }
    String below = path.replaceFirst("^/api/months/\\{month}/", "");
    return cell.contains("`" + row.method() + " " + path + "`")
        // The document writes the paths below a month once: GET overview, suppliers, ...
        || (path.startsWith("/api/months/{month}/")
            && row.method() == HttpMethod.GET
            && cell.contains("below `/api/months/{month}`")
            && (cell.contains("`" + below + "`") || cell.contains("`GET " + below + "`")));
  }

  /** The line of the document that rules a row of TABLE, or the catch-all line, or null. */
  private static DocRow ruling(List<DocRow> doc, Row row) {
    for (DocRow candidate : doc) {
      if (!candidate.endpoints().startsWith(CATCH_ALL) && isNamed(candidate.endpoints(), row)) {
        return candidate;
      }
    }
    boolean closed = row.path().startsWith("/api/") || row.path().startsWith("/actuator");
    return closed
        ? doc.stream().filter(d -> d.endpoints().startsWith(CATCH_ALL)).findFirst().orElse(null)
        : null;
  }

  /** Rows of TABLE that the text does not rule, or rules with other answers than the table has. */
  private static List<String> differencesFrom(String document, List<Row> rows) {
    List<DocRow> doc = parse(document);
    List<String> differences = new ArrayList<>();
    for (Row row : rows) {
      DocRow ruling = ruling(doc, row);
      String what = row.method() + " " + row.path();
      if (ruling == null) {
        differences.add(what + " has no line in the document");
      } else if (ruling.nobody() != row.nobody()
          || ruling.preparer() != row.preparer()
          || ruling.approver() != row.approver()
          || ruling.administrator() != row.administrator()) {
        differences.add(
            what
                + " is "
                + List.of(row.nobody(), row.preparer(), row.approver(), row.administrator())
                + " in this test and "
                + List.of(
                    ruling.nobody(), ruling.preparer(), ruling.approver(), ruling.administrator())
                + " in the document");
      }
    }
    return differences;
  }

  /**
   * Rows of TABLE under /api that the text names only through the catch-all line, or not at all.
   */
  private static List<String> rowsMissingFrom(String document, List<Row> rows) {
    List<DocRow> doc = parse(document);
    List<String> missing = new ArrayList<>();
    for (Row row : rows) {
      boolean catchAll =
          row.nobody() == 401
              && row.preparer() == 403
              && row.approver() == 403
              && row.administrator() == 403;
      if (catchAll || row.path().equals("/api/login")) {
        continue;
      }
      if (doc.stream()
          .noneMatch(d -> !d.endpoints().startsWith(CATCH_ALL) && isNamed(d.endpoints(), row))) {
        missing.add(row.method() + " " + row.path());
      }
    }
    return missing;
  }

  @Test
  @Tag("T13")
  void everyRowOfTheTableIsNamedInTheDocument() throws IOException {
    assertThat(rowsMissingFrom(documentTable(), TABLE))
        .as("rows of TABLE that docs/security.md does not name")
        .isEmpty();
  }

  @Test
  @Tag("R17")
  void everyAnswerOfTheTableIsTheAnswerOfTheDocument() throws IOException {
    assertThat(differencesFrom(documentTable(), TABLE))
        .as("answers of TABLE that differ from docs/security.md")
        .isEmpty();
  }

  /** A small table in the shape of the document, so that the checks run on their own copy. */
  private static final String SAMPLE =
      """
      ## Who may do what

      | Endpoint | Nobody signed in | Preparer | Approver | Administrator |
      |---|---|---|---|---|
      | `GET /api/info`, the screens | Yes | Yes | Yes | Yes |
      | `GET /api/months`, and below `/api/months/{month}`: `GET overview`, `suppliers` | 401 | Yes | Yes | Yes |
      | `POST /api/approvals` | 401 | 403 | Yes | 403 |
      | `GET /api/demo/samples` | 401 | Yes, or 404 without demo mode | Yes, or 404 without demo mode | Yes, or 404 without demo mode |
      | Anything else below `/api` or `/actuator` | 401 | 403 | 403 | 403 |
      """;

  private static final List<Row> SAMPLE_ROWS =
      List.of(
          new Row(HttpMethod.GET, "/api/info", YES, YES, YES, YES),
          new Row(HttpMethod.GET, "/sign-in", YES, YES, YES, YES),
          new Row(HttpMethod.GET, "/api/months", 401, YES, YES, YES),
          new Row(HttpMethod.GET, "/api/months/2026-10/suppliers", 401, YES, YES, YES),
          new Row(HttpMethod.POST, "/api/approvals", 401, 403, YES, 403),
          new Row(HttpMethod.GET, "/api/demo/samples", 401, YES, YES, YES),
          new Row(HttpMethod.GET, "/api/anything-else", 401, 403, 403, 403),
          new Row(HttpMethod.DELETE, "/api/me", 401, 403, 403, 403));

  @Test
  @Tag("T13")
  void theCheckOfTheAnswersAcceptsATableThatAgreesWithTheDocument() {
    assertThat(differencesFrom(SAMPLE, SAMPLE_ROWS)).isEmpty();
    assertThat(rowsMissingFrom(SAMPLE, SAMPLE_ROWS)).isEmpty();
  }

  @Test
  @Tag("T13")
  void theCheckOfTheAnswersFindsARoleWhoseAnswerDiffersFromTheDocument() {
    // The preparer may approve, the approver may not, and nobody gets a 403 instead of a 401.
    String changed =
        SAMPLE
            .replace(
                "| `POST /api/approvals` | 401 | 403 | Yes | 403 |",
                "| `POST /api/approvals` | 401 | Yes | 403 | 403 |")
            .replace(
                "| `GET /api/months`, and below `/api/months/{month}`: `GET overview`, `suppliers` | 401 |",
                "| `GET /api/months`, and below `/api/months/{month}`: `GET overview`, `suppliers` | 403 |");

    assertThat(differencesFrom(changed, SAMPLE_ROWS))
        .hasSize(3)
        .anyMatch(d -> d.startsWith("POST /api/approvals is [401, 403, 0, 403]"))
        .anyMatch(d -> d.startsWith("GET /api/months is [401, 0, 0, 0]"))
        .anyMatch(d -> d.startsWith("GET /api/months/2026-10/suppliers is [401, 0, 0, 0]"));
  }

  @Test
  @Tag("T13")
  void theCheckOfTheAnswersFindsTheCatchAllLineChangedAndARowWithoutALine() {
    String changed =
        SAMPLE.replace(
            "| Anything else below `/api` or `/actuator` | 401 | 403 | 403 | 403 |",
            "| Anything else below `/api` or `/actuator` | 401 | 403 | Yes | 403 |");
    assertThat(differencesFrom(changed, SAMPLE_ROWS)).hasSize(2);

    String noCatchAll = SAMPLE.replace("Anything else below", "Something");
    assertThat(differencesFrom(noCatchAll, SAMPLE_ROWS))
        .anyMatch(d -> d.contains("has no line in the document"));

    String withoutRow = SAMPLE.replace("`POST /api/approvals`", "");
    assertThat(rowsMissingFrom(withoutRow, SAMPLE_ROWS)).containsExactly("POST /api/approvals");
    assertThat(rowsMissingFrom(SAMPLE.replace("`suppliers`", ""), SAMPLE_ROWS))
        .containsExactly("GET /api/months/2026-10/suppliers");
  }

  @Test
  @Tag("T13")
  void theCheckForMissingRowsFindsAnEndpointThatTheTableLacks() {
    assertThat(isInTheTable("GET", "/api/months/{month}/overview")).isTrue();
    assertThat(isInTheTable("GET", "/api/brand-new")).isFalse();
    assertThat(isInTheTable("DELETE", "/api/months/{month}/overview")).isFalse();
  }

  /** A path variable such as {month} matches any one segment of a row's path. */
  private static boolean isInTheTable(String method, String pattern) {
    Pattern regex = Pattern.compile(pattern.replaceAll("\\{[^/}]+}", "[^/]+"));
    return TABLE.stream()
        .filter(row ->
            row.method().name().equals(method)
                && !row.path().contains("anything-else")
                && !(row.nobody() == 401
                    && row.preparer() == 403
                    && row.approver() == 403
                    && row.administrator() == 403))
        .anyMatch(row -> regex.matcher(row.path()).matches());
  }

  @TestFactory
  @Tag("R17")
  List<DynamicTest> everyRowOfTheTableHoldsForEveryKindOfUser() {
    List<DynamicTest> tests = new ArrayList<>();
    for (Row row : TABLE) {
      tests.add(check(row, "nobody", () -> null, row.nobody()));
      tests.add(
          check(
              row,
              "preparer",
              () -> SignIn.as(mvc, "demo-preparer", "demo-preparer-pass"),
              row.preparer()));
      tests.add(
          check(
              row,
              "approver",
              () -> SignIn.as(mvc, "demo-approver", "demo-approver-pass"),
              row.approver()));
      tests.add(check(row, "administrator", this::signInAsAdministrator, row.administrator()));
    }
    return tests;
  }

  /** No password opens an administrator's account yet, so the session is made as VM-78 will. */
  private Cookie signInAsAdministrator() {
    return SignIn.sessionOf(
        sessions,
        jdbc.queryForObject("SELECT id FROM app_user WHERE username = 'matrix-admin'", Long.class));
  }

  @BeforeEach
  void addAnAdministrator() {
    jdbc.update(
        "INSERT INTO app_user (username, password_hash, display_name, role, email) VALUES"
            + " ('matrix-admin', 'no password opens this', 'Matrix Admin', 'ADMIN',"
            + " 'matrix-admin@vatmatch.example') ON CONFLICT (username) DO NOTHING");
  }

  @AfterEach
  void removeTheAdministrator() {
    // Signing out as the administrator is a row of the table, and its event points at the account.
    jdbc.update("DELETE FROM access_event");
    jdbc.update("DELETE FROM app_user WHERE username = 'matrix-admin'");
  }

  @Test
  @Tag("R25")
  void anAdministratorIsSignedInAsOne() throws Exception {
    assertThat(
            mvc.perform(MockMvcRequestBuilders.get("/api/me").cookie(signInAsAdministrator()))
                .andReturn()
                .getResponse()
                .getContentAsString())
        .contains("\"role\":\"ADMIN\"");
  }

  private DynamicTest check(Row row, String who, Callable<Cookie> signIn, int expected) {
    String name = who + " " + row.method() + " " + row.path();
    return DynamicTest.dynamicTest(
        name,
        () -> {
          Cookie session = signIn.call();
          // A change request carries the token like the screens do, so a refusal is the role's.
          Cookie token =
              mvc.perform(MockMvcRequestBuilders.get("/api/info"))
                  .andReturn()
                  .getResponse()
                  .getCookie("XSRF-TOKEN");
          MockHttpServletRequestBuilder request =
              MockMvcRequestBuilders.request(row.method(), row.path())
                  .cookie(token)
                  .header("X-XSRF-TOKEN", token.getValue())
                  .contentType("application/json")
                  .content("{}");
          if (session != null) {
            request.cookie(session);
          }
          var answer = mvc.perform(request).andReturn().getResponse();
          int status = answer.getStatus();
          if (expected == YES && row.path().equals("/api/sign-in/resend")) {
            // Open to everybody, and it answers for itself that there is no sign-in to go on with.
            // A refusal by the rules would have the code NOT_SIGNED_IN.
            assertThat(answer.getContentAsString()).as(name).contains("SIGN_IN_OVER");
          } else if (expected == YES) {
            assertThat(status).as(name).isNotIn(401, 403);
          } else {
            assertThat(status).as(name).isEqualTo(expected);
          }
        });
  }
}
