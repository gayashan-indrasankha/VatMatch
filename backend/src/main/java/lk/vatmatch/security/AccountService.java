package lk.vatmatch.security;

import java.util.Objects;
import java.util.Optional;
import lk.vatmatch.common.CurrentUser;
import lk.vatmatch.common.Role;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/**
 * Finds the active accounts of the current mode. An invited or disabled account is not found, and a
 * demo account is not found when demo mode is off.
 */
@Service
class AccountService implements UserDetailsService {

  private final JdbcTemplate jdbc;
  private final Mode mode;

  AccountService(JdbcTemplate jdbc, Mode mode) {
    this.jdbc = jdbc;
    this.mode = mode;
  }

  /**
   * An account that the settings made, for the sign-in with a password alone (until VM-83). An
   * account that a person made is never found here, whatever it is called: it needs a code.
   */
  @Override
  public UserDetails loadUserByUsername(String username) {
    // Asked first, so a typed text that is none of these names never reaches the database.
    if (!mode.usernames().contains(username)) {
      throw new UsernameNotFoundException("No account");
    }
    String madeBySettings = mode.demo() ? "demo" : "email IS NULL AND NOT demo";
    return find(madeBySettings + " AND username = ?", username)
        .orElseThrow(() -> new UsernameNotFoundException("No account"));
  }

  /** The account as it is now, for a request with a session. */
  Optional<Account> findById(long id) {
    return find("id = ?", id);
  }

  private Optional<Account> find(String condition, Object value) {
    return jdbc
        .query(
            "SELECT id, auth_version, username, display_name, role, password_hash,"
                + " email IS NOT NULL AND NOT demo AS own FROM app_user"
                + " WHERE state = 'ACTIVE' AND "
                + condition,
            (rows, n) ->
                mode.allows(rows.getString("username"), rows.getBoolean("own"))
                    ? new Account(
                        rows.getLong("id"),
                        rows.getInt("auth_version"),
                        new CurrentUser(
                            rows.getString("username"),
                            rows.getString("display_name"),
                            Role.valueOf(rows.getString("role"))),
                        rows.getString("password_hash"))
                    : null,
            value)
        .stream()
        .filter(Objects::nonNull)
        .findFirst();
  }
}
