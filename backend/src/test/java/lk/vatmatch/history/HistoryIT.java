package lk.vatmatch.history;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Map;
import lk.vatmatch.DatabaseTestBase;
import lk.vatmatch.common.CurrentUser;
import lk.vatmatch.common.HasCurrentUser;
import lk.vatmatch.common.Role;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

/** R18: the history is saved with its change, a refusal on its own, and read newest first. */
@SpringBootTest(properties = "vatmatch.demo=false")
@AutoConfigureMockMvc
@Tag("R18")
class HistoryIT extends DatabaseTestBase {

  @Autowired MockMvc mvc;
  @Autowired History history;
  @Autowired JdbcTemplate jdbc;
  @Autowired TransactionTemplate transaction;

  /** A principal that the real SignedIn reads, like the one that sign-in puts in a session. */
  private record Principal(CurrentUser currentUser) implements HasCurrentUser {}

  private static void actAs(String username) {
    var principal = new Principal(new CurrentUser(username, username, Role.PREPARER));
    var authentication =
        UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of());
    SecurityContextHolder.getContext().setAuthentication(authentication);
  }

  private static HistoryDetails marker(String marker) {
    return marker(marker, null);
  }

  /** The record reference is free text in the details, so it can carry a name for the test. */
  private static HistoryDetails marker(String marker, Integer records) {
    return new HistoryDetails(
        null, null, null, null, null, null, null, null, null, null, null, null, marker, null, null,
        null, records, null, null, null, null);
  }

  private long count(String marker) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM audit_event WHERE details->>'recordRef' = ?", Long.class, marker);
  }

  @Test
  void savesTheEventWithTheChangeAndKeepsBothOrNeither() {
    actAs("preparer");
    transaction.executeWithoutResult(s -> history.record(Action.DEMO_RESET, marker("committed")));
    transaction.executeWithoutResult(s -> {
      history.record(Action.DEMO_RESET, marker("rolled-back"));
      s.setRollbackOnly();
    });

    assertThat(count("committed")).isEqualTo(1);
    assertThat(count("rolled-back")).isZero();
  }

  @Test
  void refusesToSaveAnEventWithoutTheTransactionOfItsChange() {
    actAs("preparer");

    assertThatThrownBy(() -> history.record(Action.DEMO_RESET, marker("no-tx")))
        .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
    assertThat(count("no-tx")).isZero();
  }

  @Test
  void keepsTheEventOfARefusalSavedAfterTheRefusedTransactionWasUndone() {
    actAs("approver");
    transaction.executeWithoutResult(s -> s.setRollbackOnly());

    history.recordRefusal(Action.APPROVAL_REFUSED, marker("refusal"));

    assertThat(count("refusal")).isEqualTo(1);
  }

  @Test
  void refusesToSaveARefusalInsideATransactionBecauseItWouldHoldTheLock() {
    actAs("approver");

    assertThatThrownBy(() ->
            transaction.executeWithoutResult(
                s -> history.recordRefusal(Action.APPROVAL_REFUSED, marker("inside"))))
        .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
    assertThat(count("inside")).isZero();
  }

  @Test
  void savesTheAutomaticResetAsSystemWhenNobodyIsSignedIn() {
    SecurityContextHolder.clearContext();

    transaction.executeWithoutResult(s -> history.recordAutomaticReset());

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT actor, action, details->>'automatic' AS automatic FROM audit_event"
                + " ORDER BY id DESC LIMIT 1");
    assertThat(row.get("actor")).isEqualTo("system");
    assertThat(row.get("action")).isEqualTo("DEMO_RESET");
    assertThat(row.get("automatic")).isEqualTo("true");
  }

  @Test
  void refusesAnEventOfNobodyThatIsNotTheAutomaticReset() {
    SecurityContextHolder.clearContext();

    assertThatThrownBy(() ->
            transaction.executeWithoutResult(
                s -> history.record(Action.DEMO_RESET, marker("nobody"))))
        .isInstanceOf(IllegalStateException.class);
    assertThat(count("nobody")).isZero();
  }

  @org.junit.jupiter.api.AfterEach
  void forgetTheUser() {
    SecurityContextHolder.clearContext();
  }

  private MockHttpSession signIn(String user, String password) throws Exception {
    MockHttpSession session = new MockHttpSession();
    Cookie token = mvc.perform(get("/api/info")).andReturn().getResponse().getCookie("XSRF-TOKEN");
    MvcResult result =
        mvc.perform(
                post("/api/login")
                    .session(session)
                    .cookie(token)
                    .header("X-XSRF-TOKEN", token.getValue())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(user, password)))
            .andReturn();
    assertThat(result.getResponse().getStatus()).isEqualTo(200);
    return session;
  }

  private long events() {
    return jdbc.queryForObject("SELECT count(*) FROM audit_event", Long.class);
  }

  private void postAs(MockHttpSession session, String path, boolean withToken) throws Exception {
    Cookie token = mvc.perform(get("/api/info")).andReturn().getResponse().getCookie("XSRF-TOKEN");
    var request = post(path).contentType(MediaType.APPLICATION_JSON).content("{}");
    if (session != null) {
      request.session(session);
    }
    if (withToken) {
      request.cookie(token).header("X-XSRF-TOKEN", token.getValue());
    }
    mvc.perform(request);
  }

  @Test
  void writesAnApprovalRefusedBecauseOfTheRoleWithTheUsersName() throws Exception {
    MockHttpSession preparer = signIn("preparer", PREPARER_PASSWORD);
    long before = events();

    postAs(preparer, "/api/approvals", true);

    assertThat(events()).isEqualTo(before + 1);
    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT actor, action, details::text AS d FROM audit_event ORDER BY id DESC LIMIT 1");
    assertThat(row.get("actor")).isEqualTo("preparer");
    assertThat(row.get("action")).isEqualTo("APPROVAL_REFUSED");
    assertThat((String) row.get("d")).contains("WRONG_ROLE");
  }

  @Test
  void writesAnImportRefusedBecauseOfTheRoleWithMonthAndName() throws Exception {
    MockHttpSession approver = signIn("approver", APPROVER_PASSWORD);
    long before = events();

    postAs(approver, "/api/months/2026-10/purchases", true);
    postAs(approver, "/api/supplier-documents", true);

    assertThat(events()).isEqualTo(before + 2);
    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "SELECT actor, action, details->>'month' AS month FROM audit_event ORDER BY id DESC LIMIT 2");
    assertThat(rows)
        .allSatisfy(r -> {
          assertThat(r.get("actor")).isEqualTo("approver");
          assertThat(r.get("action")).isEqualTo("IMPORT_REFUSED");
        });
    assertThat(rows.get(1).get("month")).isEqualTo("2026-10");
  }

  @Test
  void writesNothingForAMissingCsrfTokenOrAnUnknownPerson() throws Exception {
    MockHttpSession preparer = signIn("preparer", PREPARER_PASSWORD);
    long before = events();

    postAs(preparer, "/api/approvals", false);
    postAs(null, "/api/approvals", true);

    assertThat(events()).isEqualTo(before);
    Cookie token = mvc.perform(get("/api/info")).andReturn().getResponse().getCookie("XSRF-TOKEN");
    mvc.perform(
            post("/api/approvals")
                .session(preparer)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_TOKEN_MISSING"));
    assertThat(events()).isEqualTo(before);
  }

  @Test
  void writesOneRecordInTheSingularInTheSummary() throws Exception {
    actAs("preparer");
    transaction.executeWithoutResult(s -> history.record(Action.APPROVED, marker("one", 1)));
    MockHttpSession approver = signIn("approver", APPROVER_PASSWORD);

    mvc.perform(get("/api/history?size=1").session(approver))
        .andExpect(jsonPath("$.items[0].summary").value("preparer approved 1 record."));
  }

  @Test
  void listsTheNewestFirstPageByPageWithTheFieldsOfTheContract() throws Exception {
    actAs("preparer");
    for (int i = 1; i <= 3; i++) {
      int n = i;
      transaction.executeWithoutResult(s -> history.record(Action.APPROVED, marker("page", n)));
    }
    MockHttpSession approver = signIn("approver", APPROVER_PASSWORD);

    mvc.perform(get("/api/history?page=0&size=2").session(approver))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page").value(0))
        .andExpect(jsonPath("$.size").value(2))
        .andExpect(jsonPath("$.total").value(events()))
        .andExpect(jsonPath("$.items.length()").value(2))
        .andExpect(jsonPath("$.items[0].details.records").value(3))
        .andExpect(jsonPath("$.items[1].details.records").value(2))
        .andExpect(jsonPath("$.items[0].actor").value("preparer"))
        .andExpect(jsonPath("$.items[0].action").value("APPROVED"))
        .andExpect(jsonPath("$.items[0].summary").value("preparer approved 3 records."))
        .andExpect(jsonPath("$.items[0].happenedAt").isString())
        .andExpect(jsonPath("$.items[0].id").isNumber());
    mvc.perform(get("/api/history?page=1&size=2").session(approver))
        .andExpect(jsonPath("$.items[0].details.records").value(1));
  }

  @Test
  void refusesAPageSizeOutsideTheContract() throws Exception {
    MockHttpSession approver = signIn("approver", APPROVER_PASSWORD);

    mvc.perform(get("/api/history?size=201").session(approver))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    mvc.perform(get("/api/history?page=-1").session(approver)).andExpect(status().isBadRequest());
  }

  @Test
  void answers401WithoutASignIn() throws Exception {
    mvc.perform(get("/api/history")).andExpect(status().isUnauthorized());
  }
}
