package lk.vatmatch.common;

import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Answers who is signed in, for any package, without using the package security. */
@Component
public class SignedIn {

  public Optional<CurrentUser> user() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null
        && authentication.isAuthenticated()
        && authentication.getPrincipal() instanceof HasCurrentUser holder) {
      return Optional.of(holder.currentUser());
    }
    return Optional.empty();
  }

  /** For code behind a rule that already requires a sign-in, so a missing user is a bug. */
  public CurrentUser require() {
    return user().orElseThrow(() -> new IllegalStateException("Nobody is signed in."));
  }
}
