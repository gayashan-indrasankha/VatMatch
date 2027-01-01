package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;

/**
 * The limits of docs/design.md "Accounts and sign-in" (R26, T23). Demo mode is off, and a mail
 * server is set although nothing listens there, so that a person with an address can sign in.
 */
@SpringBootTest(
    properties = {
      "vatmatch.demo=false",
      "vatmatch.limits.sign-ins-per-network=50",
      "spring.mail.host=localhost",
      "spring.mail.port=1",
      "vatmatch.mail.from=vatmatch@vatmatch.example"
    })
@AutoConfigureMockMvc
@Tag("R26")
@Tag("T23")
class SignInLimitIT extends SignInTestBase {

  private static final String WRONG = "not-the-password";

  @Test
  void theOldSignInRefusesTheSixthWrongPasswordForOneNameFromOneNetwork() throws Exception {
    for (int i = 0; i < 5; i++) {
      assertThat(outcome(login("preparer", WRONG, HERE))).isEqualTo("401 NOT_SIGNED_IN");
    }

    var refused = login("preparer", PREPARER_PASSWORD, HERE);

    assertThat(outcome(refused)).isEqualTo("429 TOO_MANY_ATTEMPTS");
    // The clock stands one minute after the start of a window of 15.
    assertThat(refused.getHeader("Retry-After")).isEqualTo("840");
    // The refused request compared nothing, so it is not counted.
    assertThat(counted("WRONG_PASSWORD_FOR_ADDRESS")).isEqualTo(5);
    assertThat(counted("WRONG_PASSWORD_FROM_NETWORK")).isEqualTo(5);
    // A stranger keeps nobody else out: the owner signs in from another network.
    assertThat(outcome(login("preparer", PREPARER_PASSWORD, ELSEWHERE))).isEqualTo("200");

    time().move(Duration.ofMinutes(14));
    assertThat(outcome(login("preparer", PREPARER_PASSWORD, HERE))).isEqualTo("200");
  }

  @Test
  void theOldSignInRefusesTheThirtyFirstWrongPasswordFromOneNetwork() throws Exception {
    for (int i = 0; i < 30; i++) {
      assertThat(outcome(login("nobody-" + i, WRONG, HERE))).isEqualTo("401 NOT_SIGNED_IN");
    }

    var refused = login("approver", APPROVER_PASSWORD, HERE);

    assertThat(outcome(refused)).isEqualTo("429 TOO_MANY_ATTEMPTS");
    assertThat(refused.getHeader("Retry-After")).isEqualTo("840");
    assertThat(counted("WRONG_PASSWORD_FOR_ADDRESS")).isEqualTo(30);
    assertThat(outcome(login("approver", APPROVER_PASSWORD, ELSEWHERE))).isEqualTo("200");
  }

  @Test
  void aRightPasswordIsNotCounted() throws Exception {
    for (int i = 0; i < 8; i++) {
      assertThat(outcome(login("preparer", PREPARER_PASSWORD, HERE))).isEqualTo("200");
    }

    assertThat(counted("WRONG_PASSWORD_FOR_ADDRESS")).isZero();
    assertThat(counted("WRONG_PASSWORD_FROM_NETWORK")).isZero();
  }

  @Test
  void aPasswordOfMoreThan72BytesIsRefusedBeforeAnythingIsCounted() throws Exception {
    // 37 characters, and 74 bytes in UTF-8.
    String tooLong = "é".repeat(37);

    assertThat(outcome(login("preparer", tooLong, HERE))).isEqualTo("400 INVALID_REQUEST");

    assertThat(counted("WRONG_PASSWORD_FROM_NETWORK")).isZero();
  }

  /** R23: the old sign-in opens only the accounts that the settings made. */
  @Test
  @Tag("R23")
  void theOldSignInRefusesAPersonsAccountThatHasTheNameOfASettingAccount() throws Exception {
    jdbc.update(
        "UPDATE app_user SET email = 'made.by.a.person@vatmatch.example'"
            + " WHERE username = 'preparer'");
    try {
      assertThat(outcome(login("preparer", PREPARER_PASSWORD, HERE)))
          .isEqualTo("401 NOT_SIGNED_IN");
    } finally {
      jdbc.update("UPDATE app_user SET email = NULL WHERE username = 'preparer'");
    }
  }
}
