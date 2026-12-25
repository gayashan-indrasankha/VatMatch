package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import lk.vatmatch.DatabaseTestBase;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * The table in docs/security.md "Who may do what", row by row, as nobody, as a preparer and as an
 * approver. "Yes" means any answer that is not 401 or 403: a later task decides what the endpoint
 * does, and until then it may answer 404. A refusal must be exactly 401 or 403.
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

  private record Row(HttpMethod method, String path, int nobody, int preparer, int approver) {}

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
      rows.add(new Row(HttpMethod.GET, path, YES, YES, YES));
    }
    rows.add(new Row(HttpMethod.POST, "/api/login", YES, YES, YES));
    // Both roles
    rows.add(new Row(HttpMethod.POST, "/api/logout", 401, YES, YES));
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
      rows.add(new Row(HttpMethod.GET, path, 401, YES, YES));
    }
    rows.add(new Row(HttpMethod.POST, "/api/demo/reset", 401, YES, YES));
    // Approver only
    rows.add(new Row(HttpMethod.GET, "/api/months/2026-10/record-ids", 401, 403, YES));
    rows.add(new Row(HttpMethod.POST, "/api/approvals", 401, 403, YES));
    // Preparer only
    rows.add(new Row(HttpMethod.POST, "/api/months/2026-10/purchases", 401, YES, 403));
    rows.add(new Row(HttpMethod.POST, "/api/supplier-documents", 401, YES, 403));
    rows.add(new Row(HttpMethod.POST, "/api/records/1/notes", 401, YES, 403));
    // Anything else below /api or /actuator
    rows.add(new Row(HttpMethod.GET, "/api/anything-else", 401, 403, 403));
    rows.add(new Row(HttpMethod.POST, "/api/anything-else", 401, 403, 403));
    rows.add(new Row(HttpMethod.DELETE, "/api/me", 401, 403, 403));
    rows.add(new Row(HttpMethod.PUT, "/api/approvals", 401, 403, 403));
    rows.add(new Row(HttpMethod.GET, "/actuator/env", 401, 403, 403));
    rows.add(new Row(HttpMethod.GET, "/actuator", 401, 403, 403));
    return rows;
  }

  @Autowired MockMvc mvc;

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

  /** Rows of TABLE under /api whose endpoint the text does not name. */
  private static List<String> rowsMissingFrom(String document) {
    List<String> missing = new ArrayList<>();
    for (Row row : TABLE) {
      if (!row.path().startsWith("/api/")
          || row.path().contains("anything-else")
          || row.path().equals("/api/info")
          || row.path().equals("/api/login")
          || (row.nobody() == 401 && row.preparer() == 403 && row.approver() == 403)) {
        continue;
      }
      String path =
          row.path()
              .replace("/2026-10", "/{month}")
              .replace("/samples/some-file", "/samples/{name}")
              .replaceAll("/\\d+(?=/|$)", "/{id}");
      String named = "`" + row.method() + " " + path + "`";
      String below = path.replaceFirst("^/api/months/\\{month}/", "");
      boolean found =
          document.contains(named)
              // The document writes the paths below a month once: GET overview, suppliers, ...
              || (path.startsWith("/api/months/{month}/")
                  && row.method() == HttpMethod.GET
                  && document.contains("below `/api/months/{month}`")
                  && (document.contains("`" + below + "`")
                      || document.contains("`GET " + below + "`")));
      if (!found) {
        missing.add(row.method() + " " + path);
      }
    }
    return missing;
  }

  @Test
  @Tag("T13")
  void everyRowOfTheTableIsNamedInTheDocument() throws IOException {
    assertThat(rowsMissingFrom(documentTable()))
        .as("rows of TABLE that docs/security.md does not name")
        .isEmpty();
  }

  @Test
  @Tag("T13")
  void theCheckAgainstTheDocumentFindsARowThatTheDocumentLacks() throws IOException {
    String without =
        documentTable().replace("`POST /api/approvals`", "").replace("`suppliers`, ", "");

    assertThat(rowsMissingFrom(without))
        .containsExactlyInAnyOrder("POST /api/approvals", "GET /api/months/{month}/suppliers");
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
                && !(row.nobody() == 401 && row.preparer() == 403 && row.approver() == 403))
        .anyMatch(row -> regex.matcher(row.path()).matches());
  }

  @TestFactory
  @Tag("R17")
  List<DynamicTest> everyRowOfTheTableHoldsForEveryKindOfUser() {
    List<DynamicTest> tests = new ArrayList<>();
    for (Row row : TABLE) {
      tests.add(check(row, "nobody", null, null, row.nobody()));
      tests.add(check(row, "preparer", "demo-preparer", "demo-preparer-pass", row.preparer()));
      tests.add(check(row, "approver", "demo-approver", "demo-approver-pass", row.approver()));
    }
    return tests;
  }

  private DynamicTest check(Row row, String who, String user, String password, int expected) {
    String name = who + " " + row.method() + " " + row.path();
    return DynamicTest.dynamicTest(
        name,
        () -> {
          MockHttpSession session = user == null ? null : SignIn.as(mvc, user, password);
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
            request.session(session);
          }
          int status = mvc.perform(request).andReturn().getResponse().getStatus();
          if (expected == YES) {
            assertThat(status).as(name).isNotIn(401, 403);
          } else {
            assertThat(status).as(name).isEqualTo(expected);
          }
        });
  }
}
