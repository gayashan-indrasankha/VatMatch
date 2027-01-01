package lk.vatmatch.security;

import java.util.Collection;
import java.util.List;
import lk.vatmatch.common.CurrentUser;
import lk.vatmatch.common.HasCurrentUser;
import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * The account of one request, or of a sign-in that is under way. It is read from the database and
 * never kept in the session. The password hash is dropped after it was compared.
 */
final class Account implements UserDetails, HasCurrentUser, CredentialsContainer {

  private final long id;
  private final int authVersion;
  private final CurrentUser user;
  private String passwordHash;

  Account(long id, int authVersion, CurrentUser user, String passwordHash) {
    this.id = id;
    this.authVersion = authVersion;
    this.user = user;
    this.passwordHash = passwordHash;
  }

  long id() {
    return id;
  }

  /** A session counts only with the version that the account had when it was made. */
  int authVersion() {
    return authVersion;
  }

  @Override
  public CurrentUser currentUser() {
    return user;
  }

  @Override
  public Collection<? extends GrantedAuthority> getAuthorities() {
    return List.of(new SimpleGrantedAuthority("ROLE_" + user.role().name()));
  }

  @Override
  public String getPassword() {
    return passwordHash;
  }

  @Override
  public String getUsername() {
    return user.username();
  }

  @Override
  public void eraseCredentials() {
    passwordHash = null;
  }
}
