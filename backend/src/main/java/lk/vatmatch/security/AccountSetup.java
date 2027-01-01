package lk.vatmatch.security;

import java.util.List;
import java.util.regex.Pattern;
import lk.vatmatch.common.DemoAccounts;
import lk.vatmatch.common.EmailAddresses;
import lk.vatmatch.common.Info;
import lk.vatmatch.common.Role;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Step 3 of docs/design.md "When the application starts": the accounts of the current mode, and the
 * first administrator. A start never changes a password that a person chose.
 */
@Component
class AccountSetup {

  private static final Pattern BCRYPT = Pattern.compile("\\$2[aby]\\$\\d\\d\\$[./A-Za-z0-9]{53}");

  private static final Logger log = LoggerFactory.getLogger(AccountSetup.class);

  private final JdbcTemplate jdbc;
  private final PasswordEncoder encoder;
  private final Mode mode;
  private final String preparerHash;
  private final String approverHash;
  private final String adminEmail;

  AccountSetup(
      JdbcTemplate jdbc,
      PasswordEncoder encoder,
      Mode mode,
      @Value("${vatmatch.preparer.hash:}") String preparerHash,
      @Value("${vatmatch.approver.hash:}") String approverHash,
      @Value("${vatmatch.admin.email:}") String adminEmail) {
    this.jdbc = jdbc;
    this.encoder = encoder;
    this.mode = mode;
    this.preparerHash = preparerHash;
    this.approverHash = approverHash;
    this.adminEmail = adminEmail.strip();
  }

  /** Stops the application with a sentence that names the setting, and never shows its value. */
  void checkSettings() {
    // Optional until VM-83. A value that is there must be an address.
    if (!adminEmail.isEmpty() && !EmailAddresses.isOne(adminEmail)) {
      throw new IllegalStateException("The setting VATMATCH_ADMIN_EMAIL is not an email address.");
    }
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
        // Nobody can own an address that ends in .example, so nothing is ever sent to it.
        String email = demo.username() + "@vatmatch.example";
        try {
          save(demo.username(), demo.displayName(), demo.role(), demo.password(), null, email);
        } catch (DuplicateKeyException taken) {
          // A username is handled by the statement, so this is the address. The database error is
          // not kept as the cause, because its message has the address.
          throw new IllegalStateException(
              "An account already has the address of a demo account, perhaps the one of"
                  + " VATMATCH_ADMIN_EMAIL, so the application stops.");
        }
      }
    } else {
      save(Mode.PREPARER, "Preparer", Role.PREPARER, null, preparerHash, null);
      save(Mode.APPROVER, "Approver", Role.APPROVER, null, approverHash, null);
    }
    ensureAdministrator();
  }

  /**
   * What is saved under a username. A person's own account has an address and is not a demo one.
   */
  private record Saved(String passwordHash, boolean own) {}

  /**
   * A demo password is hashed here. It is saved again only when it changed, as BCrypt salts differ.
   * A changed password raises auth_version, so the sessions made with the old one end. They are
   * kept in the database and would survive the restart. A demo account is the one with an address.
   */
  private void save(
      String username,
      String displayName,
      Role role,
      String password,
      String hash,
      String demoEmail) {
    Saved saved =
        jdbc
            .query(
                "SELECT password_hash, email IS NOT NULL AND NOT demo AS own FROM app_user"
                    + " WHERE username = ?",
                (rows, n) -> new Saved(rows.getString(1), rows.getBoolean(2)),
                username)
            .stream()
            .findFirst()
            .orElse(null);
    if (saved != null && saved.own()) {
      return;
    }
    boolean same =
        saved != null
            && (password != null
                ? encoder.matches(password, saved.passwordHash())
                : hash.equals(saved.passwordHash()));
    if (same) {
      jdbc.update(
          "UPDATE app_user SET display_name = ?, role = ?, email = ?, demo = ? WHERE username = ?",
          displayName,
          role.name(),
          demoEmail,
          demoEmail != null,
          username);
      return;
    }
    String newHash = password != null ? encoder.encode(password) : hash;
    jdbc.update(
        """
        INSERT INTO app_user (username, password_hash, display_name, role, email, demo)
        VALUES (?, ?, ?, ?, ?, ?)
        ON CONFLICT (username) DO UPDATE
          SET password_hash = EXCLUDED.password_hash,
              auth_version = app_user.auth_version + 1,
              display_name = EXCLUDED.display_name,
              role = EXCLUDED.role,
              email = EXCLUDED.email,
              demo = EXCLUDED.demo
        """,
        username,
        newHash,
        displayName,
        role.name(),
        demoEmail,
        demoEmail != null);
  }

  /**
   * The account of VATMATCH_ADMIN_EMAIL, created as invited, without a password. The setting is for
   * getting the first administrator in, so it is not looked at while one is active. While the
   * invited one never chose a password, a changed setting changes the address, so that a mistyped
   * one can be corrected. The lock on the company row, taken before, lets two copies that start
   * together do this one after the other.
   */
  private void ensureAdministrator() {
    if (adminEmail.isEmpty()) {
      return;
    }
    List<String> states =
        jdbc.queryForList("SELECT state FROM app_user WHERE role = 'ADMIN'", String.class);
    if (states.contains("ACTIVE")) {
      return;
    }
    List<String> roles =
        jdbc.queryForList(
            "SELECT role FROM app_user WHERE lower(email) = lower(?)", String.class, adminEmail);
    if (!roles.isEmpty()) {
      if (!roles.getFirst().equals(Role.ADMIN.name())) {
        throw new IllegalStateException(
            "The setting VATMATCH_ADMIN_EMAIL is the address of a preparer or approver. Nobody has"
                + " two roles, so the application stops.");
      }
      return;
    }
    if (states.isEmpty()) {
      jdbc.update(
          "INSERT INTO app_user (username, display_name, role, email, state)"
              + " VALUES ('admin', 'Administrator', 'ADMIN', ?, 'INVITED')",
          adminEmail);
    } else if (states.contains("INVITED")) {
      // Without an active administrator nobody could invite another one, so this is the first.
      // The state is asked again by the update itself: an account that became active while this
      // waited for it keeps its address.
      int changed =
          jdbc.update(
              "UPDATE app_user SET email = ? WHERE state = 'INVITED' AND id ="
                  + " (SELECT min(id) FROM app_user WHERE role = 'ADMIN' AND state = 'INVITED')",
              adminEmail);
      if (changed == 1) {
        log.info("The invited administrator got the new address of VATMATCH_ADMIN_EMAIL.");
      }
    } else {
      throw new IllegalStateException(
          "The setting VATMATCH_ADMIN_EMAIL is not the address of the administrator, and the"
              + " administrator is disabled. A second one is not created, so the application stops.");
    }
  }
}
