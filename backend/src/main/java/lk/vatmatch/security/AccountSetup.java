package lk.vatmatch.security;

import java.util.regex.Pattern;
import lk.vatmatch.common.DemoAccounts;
import lk.vatmatch.common.Info;
import lk.vatmatch.common.Role;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Step 3 of docs/design.md "When the application starts": one account for each role. */
@Component
class AccountSetup {

  private static final Pattern BCRYPT = Pattern.compile("\\$2[aby]\\$\\d\\d\\$[./A-Za-z0-9]{53}");

  private final JdbcTemplate jdbc;
  private final PasswordEncoder encoder;
  private final Mode mode;
  private final String preparerHash;
  private final String approverHash;

  AccountSetup(
      JdbcTemplate jdbc,
      PasswordEncoder encoder,
      Mode mode,
      @Value("${vatmatch.preparer.hash:}") String preparerHash,
      @Value("${vatmatch.approver.hash:}") String approverHash) {
    this.jdbc = jdbc;
    this.encoder = encoder;
    this.mode = mode;
    this.preparerHash = preparerHash;
    this.approverHash = approverHash;
  }

  /** Stops the application with a sentence that names the setting, and never shows its value. */
  void checkSettings() {
    if (mode.demo()) {
      return;
    }
    check("VATMATCH_PREPARER_HASH", preparerHash);
    check("VATMATCH_APPROVER_HASH", approverHash);
  }

  private static void check(String setting, String value) {
    if (value.isBlank()) {
      throw new IllegalStateException("The setting " + setting + " is missing.");
    }
    if (!BCRYPT.matcher(value).matches()) {
      throw new IllegalStateException("The setting " + setting + " is not a BCrypt hash.");
    }
  }

  /** Needs a transaction. Creates the accounts, or gives them the password of the settings. */
  void ensureAccounts() {
    if (mode.demo()) {
      for (Info.DemoAccount demo : DemoAccounts.ALL) {
        save(demo.username(), demo.displayName(), demo.role(), demo.password(), null);
      }
    } else {
      save(Mode.PREPARER, "Preparer", Role.PREPARER, null, preparerHash);
      save(Mode.APPROVER, "Approver", Role.APPROVER, null, approverHash);
    }
  }

  /**
   * A demo password is hashed here. It is saved again only when it changed, as BCrypt salts differ.
   * A changed password raises auth_version, so the sessions made with the old one end. They are
   * kept in the database and would survive the restart.
   */
  private void save(String username, String displayName, Role role, String password, String hash) {
    String saved =
        jdbc
            .query(
                "SELECT password_hash FROM app_user WHERE username = ?",
                (rows, n) -> rows.getString(1),
                username)
            .stream()
            .findFirst()
            .orElse(null);
    boolean same =
        saved != null && (password != null ? encoder.matches(password, saved) : saved.equals(hash));
    if (same) {
      jdbc.update(
          "UPDATE app_user SET display_name = ?, role = ? WHERE username = ?",
          displayName,
          role.name(),
          username);
      return;
    }
    String newHash = password != null ? encoder.encode(password) : hash;
    jdbc.update(
        """
        INSERT INTO app_user (username, password_hash, display_name, role) VALUES (?, ?, ?, ?)
        ON CONFLICT (username) DO UPDATE
          SET password_hash = EXCLUDED.password_hash,
              auth_version = app_user.auth_version + 1,
              display_name = EXCLUDED.display_name,
              role = EXCLUDED.role
        """,
        username,
        newHash,
        displayName,
        role.name());
  }
}
