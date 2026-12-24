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
 * What is kept in the session of a signed-in person. The password hash is dropped after sign-in.
 */
final class Account implements UserDetails, HasCurrentUser, CredentialsContainer {

  private final CurrentUser user;
  private String passwordHash;

  Account(CurrentUser user, String passwordHash) {
    this.user = user;
    this.passwordHash = passwordHash;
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
