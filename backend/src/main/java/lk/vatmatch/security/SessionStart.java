package lk.vatmatch.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lk.vatmatch.common.CurrentUser;
import lk.vatmatch.common.SignedIn;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.stereotype.Component;

/** The last step of both ways to sign in: a new session, a new CSRF token and the access event. */
@Component
class SessionStart {

  private final SecurityContextRepository contexts;
  private final SessionAuthenticationStrategy newCsrfToken;
  private final SignedIn signedIn;
  private final JdbcIndexedSessionRepository sessions;
  private final AccessEvents events;

  SessionStart(
      SecurityContextRepository contexts,
      SignedIn signedIn,
      CookieCsrfTokenRepository csrfTokens,
      JdbcIndexedSessionRepository sessions,
      AccessEvents events) {
    this.contexts = contexts;
    this.signedIn = signedIn;
    this.sessions = sessions;
    this.events = events;
    this.newCsrfToken = new CsrfAuthenticationStrategy(csrfTokens);
  }

  CurrentUser start(
      Authentication result, HttpServletRequest request, HttpServletResponse response) {
    // Before the session is made, so that there is no sign-in without its event.
    events.add(AccessEvents.Kind.SIGNED_IN, result.getName(), request.getRemoteAddr());
    // A session from before sign-in must not stay valid after it (T15). It is ended and not only
    // renamed, so that the 12 hours count from this sign-in.
    HttpSession before = request.getSession(false);
    if (before != null) {
      before.invalidate();
    }
    // No timer deletes the sessions whose time is over, because it would keep the database awake.
    sessions.cleanUpExpiredSessions();
    // Like Spring's own form login: the browser gets a new XSRF-TOKEN cookie with the sign-in.
    newCsrfToken.onAuthentication(result, request, response);
    // The strategy deletes the old cookie and only prepares a new token. Reading it makes the
    // answer carry the new cookie, so the next change request needs no GET first.
    if (request.getAttribute(CsrfToken.class.getName()) instanceof CsrfToken fresh) {
      fresh.getToken();
    }
    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(result);
    SecurityContextHolder.setContext(context);
    contexts.saveContext(context, request, response);
    return signedIn.require();
  }
}
