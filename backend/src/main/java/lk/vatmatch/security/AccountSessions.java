package lk.vatmatch.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.convert.ConversionFailedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpRequestResponseHolder;
import org.springframework.security.web.context.SecurityContextRepository;

/**
 * What a session keeps of a sign-in: the id of the account and its auth_version, and no object of
 * the application. Every request reads the account again, so a change of the account counts at the
 * next click. A session with another version, or of an account that the mode does not have, or one
 * that began too long ago, counts as signed out and is deleted.
 */
final class AccountSessions implements SecurityContextRepository {

  static final String ACCOUNT_ID = "accountId";
  static final String AUTH_VERSION = "authVersion";

  private static final Logger log = LoggerFactory.getLogger(AccountSessions.class);

  /** A session ends this long after the sign-in, however much it is used. */
  private static final Duration LONGEST = Duration.ofHours(12);

  private final AccountService accounts;
  private final Clock clock;

  AccountSessions(AccountService accounts, Clock clock) {
    this.accounts = accounts;
    this.clock = clock;
  }

  /**
   * Marked as deprecated in the interface, but it must still be there. Spring Security calls it
   * through loadDeferredContext, so the session and the account are read only when a request asks
   * who is signed in. The page, its files, /api/info and the health check never do
   * (DatabaseAwayIT).
   */
  @Override
  @SuppressWarnings("deprecation")
  public SecurityContext loadContext(HttpRequestResponseHolder holder) {
    SecurityContext context = SecurityContextHolder.createEmptyContext();
    HttpSession session = holder.getRequest().getSession(false);
    if (session == null) {
      return context;
    }
    Object heldId;
    Object heldVersion;
    try {
      // A value is read from its bytes only here, when it is asked for.
      heldId = session.getAttribute(ACCOUNT_ID);
      heldVersion = session.getAttribute(AUTH_VERSION);
    } catch (ConversionFailedException refused) {
      log.warn("A session held a value that a session may not hold. It was ended.");
      session.invalidate();
      return context;
    }
    if (!(heldId instanceof Long id) || !(heldVersion instanceof Integer version)) {
      return context;
    }
    Instant end = Instant.ofEpochMilli(session.getCreationTime()).plus(LONGEST);
    Optional<Account> account =
        clock.instant().isBefore(end)
            ? accounts.findById(id).filter(found -> found.authVersion() == version)
            : Optional.empty();
    if (account.isEmpty()) {
      session.invalidate();
      return context;
    }
    account.get().eraseCredentials();
    context.setAuthentication(
        UsernamePasswordAuthenticationToken.authenticated(
            account.get(), null, account.get().getAuthorities()));
    return context;
  }

  @Override
  public void saveContext(
      SecurityContext context, HttpServletRequest request, HttpServletResponse response) {
    if (context.getAuthentication() != null
        && context.getAuthentication().getPrincipal() instanceof Account account) {
      HttpSession session = request.getSession(true);
      session.setAttribute(ACCOUNT_ID, account.id());
      session.setAttribute(AUTH_VERSION, account.authVersion());
    }
  }

  @Override
  public boolean containsContext(HttpServletRequest request) {
    HttpSession session = request.getSession(false);
    // Only the names, so that no value is read here.
    return session != null && Collections.list(session.getAttributeNames()).contains(ACCOUNT_ID);
  }
}
