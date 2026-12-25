package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import lk.vatmatch.DatabaseTestBase;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * The table in docs/security.md "Who may do what", row by row, as nobody, as a preparer and as an
 * approver. "Yes" means any answer that is not 401 or 403: a later task decides what the endpoint
 * does, and until then it may answer 404. A refusal must be exactly 401 or 403.
 *
 * <p>This checks the rules of the package security. VM-27 adds the check that every endpoint of the
 * code is in the table.
 */
@SpringBootTest(properties = "vatmatch.demo=false")
@AutoConfigureMockMvc
class AccessTableIT extends DatabaseTestBase {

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

  @TestFactory
  @Tag("R17")
  List<DynamicTest> everyRowOfTheTableHoldsForEveryKindOfUser() {
    List<DynamicTest> tests = new ArrayList<>();
    for (Row row : TABLE) {
      tests.add(check(row, "nobody", null, null, row.nobody()));
      tests.add(check(row, "preparer", "preparer", PREPARER_PASSWORD, row.preparer()));
      tests.add(check(row, "approver", "approver", APPROVER_PASSWORD, row.approver()));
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
