package lk.vatmatch.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import jakarta.servlet.http.Cookie;
import java.io.UnsupportedEncodingException;
import java.time.Clock;
import lk.vatmatch.DatabaseTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the tests of the sign-in share: a clock that they move, people with an address, requests
 * from a network address of their choice, and a database with nothing counted and nobody waiting.
 */
abstract class SignInTestBase extends DatabaseTestBase {

  static final String PASSWORD = "a-made-up-password-1";
  static final String HERE = "192.0.2.10";
  static final String ELSEWHERE = "198.51.100.20";

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired JsonMapper json;

  @TestBean Clock clock;

  static Clock clock() {
    return new SettableClock();
  }

  SettableClock time() {
    return (SettableClock) clock;
  }

  @BeforeEach
  void nothingCountedAndNobodyWaiting() {
    time().standAtTheStartOfThisHour();
    empty();
  }

  @AfterEach
  void removeThePeople() {
    empty();
    jdbc.update("DELETE FROM app_user WHERE email LIKE '%@people.example'");
  }

  private void empty() {
    jdbc.update("DELETE FROM pending_sign_in");
    jdbc.update("DELETE FROM attempt_count");
    jdbc.update("DELETE FROM access_event");
  }

  /** A person with the role of an administrator, who has the password of {@link #PASSWORD}. */
  long person(String name) {
    return jdbc.queryForObject(
        "INSERT INTO app_user (username, password_hash, display_name, role, email)"
            + " VALUES (?, ?, 'A made-up person', 'ADMIN', ?) RETURNING id",
        Long.class,
        name,
        encoder.encode(PASSWORD),
        name + "@people.example");
  }

  MockHttpServletResponse send(String path, String body, String from, Cookie... cookies)
      throws Exception {
    var request =
        post(path)
            .with(SignIn.csrf(mvc))
            .with(changed -> {
              changed.setRemoteAddr(from);
              return changed;
            });
    if (cookies.length > 0) {
      request.cookie(cookies);
    }
    if (body != null) {
      request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
    return mvc.perform(request).andReturn().getResponse();
  }

  MockHttpServletResponse login(String name, String password, String from) throws Exception {
    return send("/api/login", body("username", name, "password", password), from);
  }

  MockHttpServletResponse signIn(String email, String password, String from) throws Exception {
    return send("/api/sign-in", body("email", email, "password", password), from);
  }

  MockHttpServletResponse typeCode(Cookie pending, String code, String from) throws Exception {
    return send("/api/sign-in/code", body("code", code), from, pending);
  }

  MockHttpServletResponse resend(Cookie pending, String from) throws Exception {
    return send("/api/sign-in/resend", null, from, pending);
  }

  String body(String... namesAndValues) {
    var body = json.createObjectNode();
    for (int i = 0; i < namesAndValues.length; i += 2) {
      body.put(namesAndValues[i], namesAndValues[i + 1]);
    }
    return body.toString();
  }

  /** The field of the answer, or "" if it has none. */
  String field(MockHttpServletResponse answer, String name) {
    try {
      return json.readTree(answer.getContentAsString()).path(name).asString("");
    } catch (UnsupportedEncodingException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The status and, for a refusal, the code of the problem, such as "401 WRONG_CODE". */
  String outcome(MockHttpServletResponse answer) {
    return answer.getStatus() < 400
        ? Integer.toString(answer.getStatus())
        : answer.getStatus() + " " + field(answer, "code");
  }

  /** The sum of one kind of counter, over all subjects and windows. */
  int counted(String kind) {
    return jdbc.queryForObject(
        "SELECT coalesce(sum(attempts), 0) FROM attempt_count WHERE kind = ?", Integer.class, kind);
  }
}
