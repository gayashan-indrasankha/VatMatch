package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import lk.vatmatch.DatabaseTestBase;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * T14: another website cannot send a change request as the user. Every endpoint that changes
 * something is called over real HTTP, signed in and not, without the token, with a token that does
 * not match the cookie, and with a header but no cookie. All of them must be refused as 403
 * CSRF_TOKEN_MISSING, before any role is looked at. The list of endpoints comes from Spring, so a
 * new endpoint is checked without anybody remembering it. Demo mode is on, so that POST
 * /api/demo/reset is called too: in the public demo any signed-in visitor can reach it.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "vatmatch.demo=true")
@Tag("T14")
class CsrfIT extends DatabaseTestBase {

  @LocalServerPort int port;

  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  RequestMappingHandlerMapping mappings;

  /** Every method and path (path variables filled with 1) that is not a plain read. */
  private List<String> changingEndpoints() {
    TreeSet<String> found = new TreeSet<>();
    mappings
        .getHandlerMethods()
        .keySet()
        .forEach(info -> {
          for (var method : info.getMethodsCondition().getMethods()) {
            if (method.name().equals("GET") || method.name().equals("HEAD")) {
              continue;
            }
            for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
              found.add(method.name() + " " + pattern.replaceAll("\\{[^/}]+}", "1"));
            }
          }
        });
    // Methods that no controller names are changes too, and the rules must meet them with CSRF.
    found.add("PUT /api/approvals");
    found.add("DELETE /api/me");
    found.add("PATCH /api/records/1");
    return new ArrayList<>(found);
  }

  private static void assertCsrfRefusal(HttpResponse<String> answer, String what) {
    assertThat(answer.statusCode()).as(what).isEqualTo(403);
    assertThat(answer.body()).as(what).contains("\"code\":\"CSRF_TOKEN_MISSING\"");
  }

  @Test
  void theListOfChangingEndpointsHasTheKnownOnes() {
    assertThat(changingEndpoints())
        .contains(
            "POST /api/login",
            "POST /api/logout",
            "POST /api/approvals",
            "POST /api/records/1/notes",
            "POST /api/months/1/purchases",
            "POST /api/supplier-documents",
            "PUT /api/approvals");
  }

  @Test
  void refusesEveryChangeWithoutTheTokenWhetherSignedInOrNot() throws Exception {
    Http http = new Http(port);
    Http.Who preparer = http.signIn("demo-preparer", "demo-preparer-pass");
    Http.Who approver = http.signIn("demo-approver", "demo-approver-pass");
    for (String endpoint : changingEndpoints()) {
      String[] parts = endpoint.split(" ");
      // The session cookie only: what a page on another site causes the browser to send.
      String session = preparer.cookies().split(";")[0];
      String approverSession = approver.cookies().split(";")[0];
      assertCsrfRefusal(
          http.json(parts[0], parts[1], new Http.Who(session, null), "{}"),
          "preparer, no token: " + endpoint);
      assertCsrfRefusal(
          http.json(parts[0], parts[1], new Http.Who(approverSession, null), "{}"),
          "approver, no token: " + endpoint);
      assertCsrfRefusal(http.json(parts[0], parts[1], null, "{}"), "nobody, no token: " + endpoint);
    }
  }

  @Test
  void refusesATokenThatIsNotTheOneInTheCookie() throws Exception {
    Http http = new Http(port);
    Http.Who preparer = http.signIn("demo-preparer", "demo-preparer-pass");
    String otherToken = http.anonymousToken();
    for (String endpoint : changingEndpoints()) {
      String[] parts = endpoint.split(" ");
      assertCsrfRefusal(
          http.json(parts[0], parts[1], new Http.Who(preparer.cookies(), otherToken), "{}"),
          "token of another visitor: " + endpoint);
      assertCsrfRefusal(
          http.json(parts[0], parts[1], new Http.Who(preparer.cookies(), "guess"), "{}"),
          "made-up token: " + endpoint);
      // The header alone, with no cookie to compare it with.
      assertCsrfRefusal(
          http.json(
              parts[0],
              parts[1],
              new Http.Who(preparer.cookies().split(";")[0], preparer.token()),
              "{}"),
          "header without the token cookie: " + endpoint);
    }
  }

  @Test
  void doesNotAskForTheTokenOnReadsAndAcceptsTheRightPair() throws Exception {
    Http http = new Http(port);
    Http.Who preparer = http.signIn("demo-preparer", "demo-preparer-pass");

    HttpResponse<String> read =
        http.send("GET", "/api/me", preparer.cookies().split(";")[0], null, null, null);
    HttpResponse<String> change = http.json("POST", "/api/logout", preparer, "{}");

    assertThat(read.statusCode()).isEqualTo(200);
    assertThat(change.statusCode()).isNotEqualTo(403);
  }

  @Test
  void handsOutATokenCookieThatAScriptMayReadAndASessionCookieThatItMayNot() throws Exception {
    Http http = new Http(port);
    HttpResponse<String> info = http.send("GET", "/api/info", null, null, null, null);
    String xsrf = Http.cookie(info, "XSRF-TOKEN");
    HttpResponse<String> login =
        http.json(
            "POST",
            "/api/login",
            new Http.Who("XSRF-TOKEN=" + xsrf, xsrf),
            "{\"username\":\"demo-preparer\",\"password\":\"%s\"}".formatted("demo-preparer-pass"));

    List<String> headers = login.headers().allValues("set-cookie");
    assertThat(headers)
        .filteredOn(c -> c.startsWith("XSRF-TOKEN="))
        .isNotEmpty()
        .noneMatch(c -> c.contains("HttpOnly"));
    assertThat(headers)
        .filteredOn(c -> c.startsWith("JSESSIONID="))
        .singleElement()
        .satisfies(c -> {
          assertThat(c).contains("HttpOnly");
          assertThat(c).contains("SameSite=Lax");
        });
  }
}
