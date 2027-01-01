package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import jakarta.servlet.http.Cookie;
import lk.vatmatch.DatabaseTestBase;
import lk.vatmatch.common.DemoAccounts;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

/** Without demo mode, the accounts of the settings sign in and the public ones are closed. */
@SpringBootTest(properties = "vatmatch.demo=false")
@AutoConfigureMockMvc
class SignInWithoutDemoIT extends DatabaseTestBase {

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @Test
  @Tag("R17")
  void signsInThePreparerAndTheApproverWithThePasswordOfTheirHash() throws Exception {
    Cookie preparer = SignIn.as(mvc, "preparer", PREPARER_PASSWORD);
    Cookie approver = SignIn.as(mvc, "approver", APPROVER_PASSWORD);

    mvc.perform(get("/api/me").cookie(preparer)).andExpect(jsonPath("$.role").value("PREPARER"));
    mvc.perform(get("/api/me").cookie(approver)).andExpect(jsonPath("$.role").value("APPROVER"));
  }

  @Test
  @Tag("R19")
  void closesTheDemoAccountsEvenWhenTheirRowsAreStillInTheDatabase() throws Exception {
    // A copy that ran in demo mode before leaves these rows behind.
    for (var demo : DemoAccounts.ALL) {
      jdbc.update(
          "INSERT INTO app_user (username, password_hash, display_name, role) VALUES (?, ?, ?, ?)"
              + " ON CONFLICT (username) DO NOTHING",
          demo.username(),
          encoder.encode(demo.password()),
          demo.displayName(),
          demo.role().name());
    }
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM app_user WHERE username LIKE 'demo-%'", Integer.class))
        .isEqualTo(2);

    for (var demo : DemoAccounts.ALL) {
      var result = SignIn.attempt(mvc, demo.username(), demo.password());
      assertThat(result.getResponse().getStatus()).isEqualTo(401);
    }
  }

  @Test
  @Tag("R17")
  void refusesThePasswordOfTheOtherRole() throws Exception {
    var result = SignIn.attempt(mvc, "approver", PREPARER_PASSWORD);

    assertThat(result.getResponse().getStatus()).isEqualTo(401);
  }

  /** This copy has no mail server, so no code could reach the person. */
  @Test
  @Tag("R23")
  void refusesAPersonAtTheNewSignInBecauseNoEmailCanBeSent() throws Exception {
    jdbc.update(
        "INSERT INTO app_user (username, password_hash, display_name, role, email) VALUES"
            + " ('without-mail', ?, 'Without Mail', 'ADMIN', 'without.mail@vatmatch.example')",
        encoder.encode("a-made-up-password-1"));
    try {
      var answer =
          mvc.perform(
                  post("/api/sign-in")
                      .with(SignIn.csrf(mvc))
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(
                          "{\"email\":\"without.mail@vatmatch.example\","
                              + "\"password\":\"a-made-up-password-1\"}"))
              .andReturn()
              .getResponse();

      assertThat(answer.getStatus()).isEqualTo(401);
      assertThat(answer.getContentAsString()).contains("NOT_SIGNED_IN");
      assertThat(jdbc.queryForObject("SELECT count(*) FROM pending_sign_in", Integer.class))
          .isZero();
    } finally {
      jdbc.update("DELETE FROM access_event");
      jdbc.update("DELETE FROM attempt_count");
      jdbc.update("DELETE FROM app_user WHERE username = 'without-mail'");
    }
  }

  @Test
  @Tag("R19")
  void infoNamesNoAccountsWithoutDemoMode() throws Exception {
    mvc.perform(get("/api/info")).andExpect(jsonPath("$.demoAccounts").isEmpty());
  }
}
