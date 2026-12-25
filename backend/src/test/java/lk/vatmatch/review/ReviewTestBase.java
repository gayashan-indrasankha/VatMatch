package lk.vatmatch.review;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import jakarta.servlet.http.Cookie;
import lk.vatmatch.DatabaseTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Signs in through the real endpoint and reads the answers as JSON. */
abstract class ReviewTestBase extends DatabaseTestBase {

  @Autowired protected MockMvc mvc;
  @Autowired protected JdbcTemplate jdbc;
  @Autowired protected JsonMapper json;

  protected ReviewData data;
  private MockHttpSession preparer;
  private MockHttpSession approver;

  @BeforeEach
  void freshData() throws Exception {
    data = new ReviewData(jdbc);
    data.clear();
    preparer = signIn("preparer", PREPARER_PASSWORD);
    approver = signIn("approver", APPROVER_PASSWORD);
  }

  private MockHttpSession signIn(String user, String password) throws Exception {
    Cookie cookie = mvc.perform(get("/api/info")).andReturn().getResponse().getCookie("XSRF-TOKEN");
    MockHttpSession session = new MockHttpSession();
    mvc.perform(
            post("/api/login")
                .session(session)
                .cookie(cookie)
                .header("X-XSRF-TOKEN", cookie.getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(user, password)))
        .andReturn();
    return session;
  }

  protected ResultActions asPreparer(String path) throws Exception {
    return mvc.perform(get(path).session(preparer));
  }

  /** Sends a value as a parameter, so MockMvc does not encode it a second time. */
  protected ResultActions asPreparer(String path, String name, String value) throws Exception {
    return mvc.perform(get(path).session(preparer).param(name, value));
  }

  protected JsonNode search(String text) throws Exception {
    return read(asPreparer("/api/months/2026-10/records", "search", text));
  }

  protected ResultActions asApprover(String path, String name, String value) throws Exception {
    return mvc.perform(get(path).session(approver).param(name, value));
  }

  /** A POST with the cookie and the header that the screens send, as the preparer. */
  protected ResultActions postAsPreparer(String path, String body) throws Exception {
    return mvc.perform(
        post(path)
            .session(preparer)
            .with(token())
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  protected ResultActions postAsApprover(String path, String body) throws Exception {
    return mvc.perform(
        post(path)
            .session(approver)
            .with(token())
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  protected ResultActions postSignedOut(String path, String body) throws Exception {
    return mvc.perform(
        post(path).with(token()).contentType(MediaType.APPLICATION_JSON).content(body));
  }

  private org.springframework.test.web.servlet.request.RequestPostProcessor token()
      throws Exception {
    Cookie cookie = mvc.perform(get("/api/info")).andReturn().getResponse().getCookie("XSRF-TOKEN");
    return request -> {
      request.setCookies(cookie);
      request.addHeader("X-XSRF-TOKEN", cookie.getValue());
      return request;
    };
  }

  protected ResultActions asApprover(String path) throws Exception {
    return mvc.perform(get(path).session(approver));
  }

  protected JsonNode read(ResultActions answer) throws Exception {
    return json.readTree(answer.andReturn().getResponse().getContentAsString());
  }

  protected JsonNode records(String query) throws Exception {
    return read(asPreparer("/api/months/2026-10/records" + query));
  }

  /** Another connection, outside the application's pool, that commits at once. */
  protected void otherConnection(String sql) {
    try (var connection =
        java.sql.DriverManager.getConnection(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
      connection.setAutoCommit(true);
      new JdbcTemplate(
              new org.springframework.jdbc.datasource.SingleConnectionDataSource(connection, true))
          .update(sql);
    } catch (java.sql.SQLException e) {
      throw new IllegalStateException(e);
    }
  }
}
