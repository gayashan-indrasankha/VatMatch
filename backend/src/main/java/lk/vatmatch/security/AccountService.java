package lk.vatmatch.security;

import java.util.Optional;
import lk.vatmatch.common.CurrentUser;
import lk.vatmatch.common.Role;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/** Finds the accounts of the current mode. A demo account is not found when demo mode is off. */
@Service
class AccountService implements UserDetailsService {

  private final JdbcTemplate jdbc;
  private final Mode mode;

  AccountService(JdbcTemplate jdbc, Mode mode) {
    this.jdbc = jdbc;
    this.mode = mode;
  }

  @Override
  public UserDetails loadUserByUsername(String username) {
    return find("username = ?", username)
        .orElseThrow(() -> new UsernameNotFoundException("No account"));
  }

  /** The account as it is now, for a request with a session. Empty if the mode does not have it. */
  Optional<Account> findById(long id) {
    return find("id = ?", id);
  }

  private Optional<Account> find(String condition, Object value) {
    return jdbc
        .query(
            "SELECT id, auth_version, username, display_name, role, password_hash FROM app_user"
                + " WHERE "
                + condition,
            (rows, n) ->
                new Account(
                    rows.getLong("id"),
                    rows.getInt("auth_version"),
                    new CurrentUser(
                        rows.getString("username"),
                        rows.getString("display_name"),
                        Role.valueOf(rows.getString("role"))),
                    rows.getString("password_hash")),
            value)
        .stream()
        .filter(account -> mode.usernames().contains(account.getUsername()))
        .findFirst();
  }
}
