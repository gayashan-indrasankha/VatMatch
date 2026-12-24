package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import lk.vatmatch.DatabaseTestBase;
import lk.vatmatch.common.DemoAccounts;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.server.servlet.ConfigurableServletWebServerFactory;
import org.springframework.boot.web.server.servlet.Session;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

/** Sign-in with the public demo accounts (R17, R19), and the session behind it (T15). */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "vatmatch.demo=true")
@AutoConfigureMockMvc
class SignInIT extends DatabaseTestBase {

  @Autowired MockMvc mvc;
  @Autowired ApplicationContext context;
  @LocalServerPort int port;

  @Test
  @Tag("R17")
  void signsInAPreparerWithTheDemoPasswordAndKnowsThemAfterwards() throws Exception {
    MockHttpSession session = SignIn.as(mvc, "demo-preparer", DemoAccounts.PREPARER.password());

    mvc.perform(get("/api/me").session(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.username").value("demo-preparer"))
        .andExpect(jsonPath("$.displayName").value("Nimal (demo)"))
        .andExpect(jsonPath("$.role").value("PREPARER"));
  }

  @Test
  @Tag("R17")
  void signsInAnApprover() throws Exception {
    MockHttpSession session = SignIn.as(mvc, "demo-approver", DemoAccounts.APPROVER.password());

    mvc.perform(get("/api/me").session(session)).andExpect(jsonPath("$.role").value("APPROVER"));
  }

  @Test
  @Tag("R17")
  void doesNotKnowAnybodyBeforeSignIn() throws Exception {
    mvc.perform(get("/api/me"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("NOT_SIGNED_IN"));
  }

  @Test
  @Tag("R17")
  void answersAWrongNameAndAWrongPasswordInTheSameWay() throws Exception {
    String wrongName =
        SignIn.attempt(mvc, new MockHttpSession(), "nobody", "whatever")
            .getResponse()
            .getContentAsString();
    String wrongPassword =
        SignIn.attempt(mvc, new MockHttpSession(), "demo-preparer", "whatever")
            .getResponse()
            .getContentAsString();

    assertThat(wrongName).contains("NOT_SIGNED_IN");
    assertThat(wrongPassword).isEqualTo(wrongName);
  }

  @Test
  @Tag("R17")
  void refusesAWrongPasswordWithStatus401() throws Exception {
    assertThat(
            SignIn.attempt(mvc, new MockHttpSession(), "demo-approver", "wrong")
                .getResponse()
                .getStatus())
        .isEqualTo(401);
  }

  @Test
  @Tag("T14")
  void refusesASignInWithoutTheCsrfToken() throws Exception {
    mvc.perform(
            post("/api/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"demo-approver\",\"password\":\"x\"}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_TOKEN_MISSING"));
  }

  @Test
  @Tag("R17")
  void refusesALoginBodyThatDoesNotFitTheContract() throws Exception {
    String longPassword = "x".repeat(73);
    mvc.perform(
            post("/api/login")
                .with(SignIn.csrf(mvc))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"a\",\"password\":\"" + longPassword + "\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    mvc.perform(
            post("/api/login")
                .with(SignIn.csrf(mvc))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"a\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
  }

  @Test
  @Tag("R17")
  void endsTheSessionAtSignOut() throws Exception {
    MockHttpSession session = SignIn.as(mvc, "demo-preparer", DemoAccounts.PREPARER.password());

    mvc.perform(post("/api/logout").session(session).with(SignIn.csrf(mvc)))
        .andExpect(status().isNoContent());
    mvc.perform(get("/api/me").session(session)).andExpect(status().isUnauthorized());
  }

  @Test
  @Tag("R17")
  void refusesSignOutWhenNobodyIsSignedIn() throws Exception {
    mvc.perform(post("/api/logout").with(SignIn.csrf(mvc)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("NOT_SIGNED_IN"));
  }

  @Test
  @Tag("R17")
  void refusesWhatNoRuleAllowsWithTheCodeForTheSituation() throws Exception {
    MockHttpSession preparer = SignIn.as(mvc, "demo-preparer", DemoAccounts.PREPARER.password());
    MockHttpSession approver = SignIn.as(mvc, "demo-approver", DemoAccounts.APPROVER.password());

    // Nobody signed in: 401. Signed in with the wrong role, or no rule at all: 403.
    mvc.perform(get("/api/no-rule-names-this")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/no-rule-names-this").session(preparer))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("WRONG_ROLE"));
    mvc.perform(post("/api/approvals").session(preparer).with(SignIn.csrf(mvc)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("WRONG_ROLE"));
    mvc.perform(post("/api/months/2026-10/purchases").session(approver).with(SignIn.csrf(mvc)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("WRONG_ROLE"));
    mvc.perform(get("/api/months/2026-10/record-ids").session(preparer))
        .andExpect(status().isForbidden());
    mvc.perform(get("/actuator/env").session(approver)).andExpect(status().isForbidden());
  }

  @Test
  @Tag("R19")
  void infoNamesTheTwoDemoAccountsInDemoMode() throws Exception {
    mvc.perform(get("/api/info"))
        .andExpect(jsonPath("$.demo").value(true))
        .andExpect(jsonPath("$.demoAccounts.length()").value(2))
        .andExpect(jsonPath("$.demoAccounts[0].username").value("demo-preparer"))
        .andExpect(jsonPath("$.demoAccounts[0].role").value("PREPARER"))
        .andExpect(jsonPath("$.demoAccounts[1].username").value("demo-approver"))
        .andExpect(jsonPath("$.demoAccounts[1].role").value("APPROVER"));
  }

  /** Calls the running server like a browser: by hand, with the cookies that it was given. */
  private HttpResponse<String> send(
      String method, String path, String cookies, String token, String body) throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Content-Type", "application/json");
    if (!cookies.isEmpty()) {
      request.header("Cookie", cookies);
    }
    if (token != null) {
      request.header("X-XSRF-TOKEN", token);
    }
    request.method(
        method,
        body == null
            ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(body));
    return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private static String cookie(HttpResponse<?> response, String name) {
    return response.headers().allValues("Set-Cookie").stream()
        .filter(c -> c.startsWith(name + "="))
        .findFirst()
        .orElseThrow(
            () -> new AssertionError("No cookie " + name + " in " + response.headers().map()));
  }

  private static String value(String setCookie) {
    return setCookie.substring(setCookie.indexOf('=') + 1, setCookie.indexOf(';'));
  }

  private HttpResponse<String> signIn(String cookies, String token) throws Exception {
    return send(
        "POST",
        "/api/login",
        cookies,
        token,
        "{\"username\":\"demo-preparer\",\"password\":\""
            + DemoAccounts.PREPARER.password()
            + "\"}");
  }

  @Test
  @Tag("T15")
  void sendsTheSessionCookieHttpOnlySecureAndSameSiteLax() throws Exception {
    String token = value(cookie(send("GET", "/api/info", "", null, null), "XSRF-TOKEN"));

    HttpResponse<String> login = signIn("XSRF-TOKEN=" + token, token);

    assertThat(login.statusCode()).isEqualTo(200);
    assertThat(cookie(login, "JSESSIONID"))
        .contains("HttpOnly")
        .contains("Secure")
        .contains("SameSite=Lax");
    assertThat(cookie(send("GET", "/api/info", "", null, null), "XSRF-TOKEN"))
        .as("a script must read the token to repeat it")
        .doesNotContain("HttpOnly");
  }

  @Test
  @Tag("T15")
  void givesANewSessionIdAtSignInAndEndsTheOldSession() throws Exception {
    String token = value(cookie(send("GET", "/api/info", "", null, null), "XSRF-TOKEN"));
    String xsrf = "XSRF-TOKEN=" + token;
    String first = value(cookie(signIn(xsrf, token), "JSESSIONID"));

    HttpResponse<String> again = signIn(xsrf + "; JSESSIONID=" + first, token);

    String second = value(cookie(again, "JSESSIONID"));
    assertThat(second).isNotEqualTo(first);
    assertThat(send("GET", "/api/me", xsrf + "; JSESSIONID=" + first, null, null).statusCode())
        .isEqualTo(401);
    assertThat(send("GET", "/api/me", xsrf + "; JSESSIONID=" + second, null, null).statusCode())
        .isEqualTo(200);
  }

  @Test
  @Tag("T15")
  @SuppressWarnings("unchecked")
  void endsASessionAfterThirtyIdleMinutes() {
    WebServerFactoryCustomizer<ConfigurableServletWebServerFactory> customizer =
        context.getBean("sessionCookie", WebServerFactoryCustomizer.class);
    ConfigurableServletWebServerFactory factory = mock(ConfigurableServletWebServerFactory.class);

    customizer.customize(factory);

    ArgumentCaptor<Session> session = ArgumentCaptor.forClass(Session.class);
    verify(factory).setSession(session.capture());
    assertThat(session.getValue().getTimeout()).isEqualTo(Duration.ofMinutes(30));
  }

  @Test
  @Tag("T14")
  void sendsANewCsrfTokenWithTheSignInThatTheNextChangeRequestCanUse() throws Exception {
    String old = value(cookie(send("GET", "/api/info", "", null, null), "XSRF-TOKEN"));

    HttpResponse<String> login = signIn("XSRF-TOKEN=" + old, old);

    // Not the cookie that deletes the old one (empty, expired), but one with a value.
    String fresh =
        login.headers().allValues("Set-Cookie").stream()
            .filter(c -> c.startsWith("XSRF-TOKEN="))
            .filter(c -> !c.startsWith("XSRF-TOKEN=;") && !c.contains("Max-Age=0"))
            .map(SignInIT::value)
            .findFirst()
            .orElseThrow(() -> new AssertionError("Sign-in sent no new XSRF-TOKEN cookie"));
    assertThat(fresh).isNotEmpty().isNotEqualTo(old);
    String session = value(cookie(login, "JSESSIONID"));
    // The next change request, with no GET in between, as the screens make it.
    HttpResponse<String> logout =
        send("POST", "/api/logout", "XSRF-TOKEN=" + fresh + "; JSESSIONID=" + session, fresh, null);
    assertThat(logout.statusCode()).isEqualTo(204);
  }

  @Test
  @Tag("R17")
  void answersAPathThatTheFirewallRefusesInTheErrorFormatWithTheHeaders() throws Exception {
    // A real server, because MockMvc tidies some of these paths before the firewall sees them.
    // Not tested: /api/me%00 is refused by Tomcat with its own HTML page before Spring runs, and
    // that page says nothing about the server.
    for (String path : new String[] {"/api/me;x=1", "/api//me", "/api/%2e%2e/api/me"}) {
      HttpResponse<String> answer = send("GET", path, "", null, null);

      assertThat(answer.statusCode()).as(path).isEqualTo(400);
      assertThat(answer.headers().firstValue("Content-Type").orElse(""))
          .as(path)
          .startsWith("application/problem+json");
      assertThat(answer.body()).as(path).contains("\"code\":\"INVALID_REQUEST\"");
      assertThat(answer.headers().firstValue("X-Content-Type-Options"))
          .as(path)
          .contains("nosniff");
      assertThat(answer.headers().firstValue("Referrer-Policy")).as(path).contains("same-origin");
      assertThat(answer.headers().firstValue("Content-Security-Policy")).as(path).isPresent();
    }
  }
}
