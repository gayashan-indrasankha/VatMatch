package lk.vatmatch.security;

import java.util.List;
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
    if (!mode.usernames().contains(username)) {
      throw new UsernameNotFoundException("No account");
    }
    List<Account> found =
        jdbc.query(
            "SELECT username, display_name, role, password_hash FROM app_user WHERE username = ?",
            (rows, n) ->
                new Account(
                    new CurrentUser(
                        rows.getString("username"),
                        rows.getString("display_name"),
                        Role.valueOf(rows.getString("role"))),
                    rows.getString("password_hash")),
            username);
    if (found.isEmpty()) {
      throw new UsernameNotFoundException("No account");
    }
    return found.getFirst();
  }
}
