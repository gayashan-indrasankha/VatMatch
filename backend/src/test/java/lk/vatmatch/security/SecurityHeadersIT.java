package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import lk.vatmatch.DatabaseTestBase;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * T22: the page cannot be shown inside another site and a file is not read as another type. The
 * four headers of docs/security.md are on every kind of answer: a page, JSON, a file, and each kind
 * of error, whoever asks. The values are written out here from the document, not taken from the
 * code.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "vatmatch.demo=false")
@AutoConfigureMockMvc
@Tag("T22")
class SecurityHeadersIT extends DatabaseTestBase {

  private static final String CSP =
      "default-src 'self'; img-src 'self' data:; frame-ancestors 'none'; base-uri 'self';"
          + " form-action 'self'";

  @Autowired MockMvc mvc;
  @LocalServerPort int port;

  private static void assertTheHeaders(MockHttpServletResponse answer, String what) {
    assertThat(answer.getHeaders("Content-Security-Policy")).as(what + " CSP").containsExactly(CSP);
    assertThat(answer.getHeaders("X-Content-Type-Options"))
        .as(what + " nosniff")
        .containsExactly("nosniff");
    assertThat(answer.getHeaders("Referrer-Policy"))
        .as(what + " referrer")
        .containsExactly("same-origin");
  }

  @Test
  void sendsTheHeadersOnPagesJsonFilesAndEveryKindOfError() throws Exception {
    MockHttpSession preparer = SignIn.as(mvc, "preparer", PREPARER_PASSWORD);
    MockHttpSession approver = SignIn.as(mvc, "approver", APPROVER_PASSWORD);
    List<String> names = new ArrayList<>();
    List<MockHttpServletResponse> answers = new ArrayList<>();
    record Call(String name, MockHttpServletRequestBuilder request) {}
    List<Call> calls =
        List.of(
            new Call("a screen", get("/")),
            new Call("a screen address", get("/sign-in")),
            new Call("info", get("/api/info")),
            new Call("health", get("/actuator/health")),
            new Call("the api description", get("/v3/api-docs")),
            new Call("200 as a preparer", get("/api/me").session(preparer)),
            new Call("a csv file", get("/api/months/2026-10/supplier-list.csv").session(approver)),
            new Call("401", get("/api/me")),
            new Call("403 wrong role", get("/api/months/2026-10/record-ids").session(preparer)),
            new Call("403 nothing allows it", get("/api/nothing").session(preparer)),
            new Call("403 no token", post("/api/logout").session(preparer)),
            new Call("404", get("/api/records/987654321").session(preparer)),
            new Call("400", get("/api/months/not-a-month/overview").session(preparer)),
            new Call("a closed actuator address", get("/actuator/env").session(approver)));
    for (Call call : calls) {
      names.add(call.name());
      answers.add(mvc.perform(call.request()).andReturn().getResponse());
    }

    for (int i = 0; i < answers.size(); i++) {
      assertTheHeaders(answers.get(i), names.get(i));
    }
    assertThat(answers).extracting(MockHttpServletResponse::getStatus).contains(200, 401, 403, 404);
  }

  @Test
  void sendsTheStrictTransportHeaderOnlyOnASecureRequest() throws Exception {
    MockHttpServletResponse secure =
        mvc.perform(get("/api/info").secure(true)).andReturn().getResponse();
    MockHttpServletResponse plain = mvc.perform(get("/api/info")).andReturn().getResponse();

    assertThat(secure.getHeaders("Strict-Transport-Security")).containsExactly("max-age=31536000");
    // A browser ignores the header over http, and a test that expected it would only show that
    // the server was started without TLS.
    assertThat(plain.getHeaders("Strict-Transport-Security")).isEmpty();
  }

  @Test
  void keepsTheHeadersOnAnErrorThatTheContainerSendsAfterSpringWasDone() throws Exception {
    // A path that the firewall refuses never reaches the filter chain, and a real server is
    // needed because MockMvc tidies the path first.
    HttpResponse<String> answer = new Http(port).send("GET", "/api/me;x=1", null, null, null, null);

    assertThat(answer.statusCode()).isEqualTo(400);
    assertThat(answer.headers().allValues("Content-Security-Policy")).containsExactly(CSP);
    assertThat(answer.headers().allValues("X-Content-Type-Options")).containsExactly("nosniff");
    assertThat(answer.headers().allValues("Referrer-Policy")).containsExactly("same-origin");
  }

  @Test
  void forbidsBeingShownInAFrameOfAnotherSite() throws Exception {
    MockHttpServletResponse page = mvc.perform(get("/")).andReturn().getResponse();

    assertThat(page.getHeader("Content-Security-Policy")).contains("frame-ancestors 'none'");
  }
}
