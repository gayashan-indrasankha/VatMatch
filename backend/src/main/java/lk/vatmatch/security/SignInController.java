package lk.vatmatch.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lk.vatmatch.common.CurrentUser;
import lk.vatmatch.common.Problems;
import lk.vatmatch.common.SignedIn;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** POST /api/login, POST /api/logout and GET /api/me (R17). */
@RestController
class SignInController {

  /** The shape is the schema Login in docs/api.yaml. */
  record Login(
      @NotNull @Size(max = 100) String username, @NotNull @Size(max = 72) String password) {}

  private final AuthenticationManager authentication;
  private final SecurityContextRepository contexts;
  private final SessionAuthenticationStrategy newCsrfToken;
  private final SignedIn signedIn;
  private final JdbcIndexedSessionRepository sessions;
  private final AccessEvents events;
  private final Mode mode;

  SignInController(
      AuthenticationManager authentication,
      SecurityContextRepository contexts,
      SignedIn signedIn,
      CookieCsrfTokenRepository csrfTokens,
      JdbcIndexedSessionRepository sessions,
      AccessEvents events,
      Mode mode) {
    this.authentication = authentication;
    this.contexts = contexts;
    this.signedIn = signedIn;
    this.sessions = sessions;
    this.events = events;
    this.mode = mode;
    this.newCsrfToken = new CsrfAuthenticationStrategy(csrfTokens);
  }

  @PostMapping(path = "/api/login", produces = MediaType.APPLICATION_JSON_VALUE)
  CurrentUser login(
      @Valid @RequestBody Login login, HttpServletRequest request, HttpServletResponse response) {
    Authentication result;
    try {
      result =
          authentication.authenticate(
              UsernamePasswordAuthenticationToken.unauthenticated(
                  login.username(), login.password()));
    } catch (InternalAuthenticationServiceException broken) {
      // The account lookup failed, for example because the database is down. That is not a wrong
      // password. Spring Security would turn an AuthenticationException into 401 again, so it
      // leaves as an ordinary error and the person gets the 500 UNEXPECTED_ERROR answer.
      throw new IllegalStateException("The account could not be looked up", broken);
    } catch (AuthenticationException refused) {
      // Only a name that can sign in here is looked up. Any other typed text goes nowhere.
      String account = mode.usernames().contains(login.username()) ? login.username() : null;
      events.add(AccessEvents.Kind.SIGN_IN_FAILED, account, request.getRemoteAddr());
      throw new WrongCredentials();
    }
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

  /** The same answer for an unknown name, a wrong password and a closed account. */
  private static final class WrongCredentials extends RuntimeException {
    WrongCredentials() {
      super(null, null, false, false);
    }
  }

  @ExceptionHandler(WrongCredentials.class)
  ProblemDetail wrongCredentials() {
    return Problems.of(
        HttpStatus.UNAUTHORIZED, "NOT_SIGNED_IN", "The username or the password is wrong.");
  }

  @PostMapping("/api/logout")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void logout(HttpServletRequest request) {
    String username = signedIn.require().username();
    HttpSession session = request.getSession(false);
    if (session != null) {
      session.invalidate();
    }
    SecurityContextHolder.clearContext();
    events.add(AccessEvents.Kind.SIGNED_OUT, username, request.getRemoteAddr());
  }

  @GetMapping(path = "/api/me", produces = MediaType.APPLICATION_JSON_VALUE)
  CurrentUser me() {
    return signedIn.require();
  }
}
