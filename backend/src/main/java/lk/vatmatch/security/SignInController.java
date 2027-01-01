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
import org.springframework.security.core.context.SecurityContextHolder;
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
  private final SessionStart sessionStart;
  private final SignedIn signedIn;
  private final AccessEvents events;
  private final Mode mode;
  private final SignInLimits limits;

  SignInController(
      AuthenticationManager authentication,
      SessionStart sessionStart,
      SignedIn signedIn,
      AccessEvents events,
      Mode mode,
      SignInLimits limits) {
    this.authentication = authentication;
    this.sessionStart = sessionStart;
    this.signedIn = signedIn;
    this.events = events;
    this.mode = mode;
    this.limits = limits;
  }

  @PostMapping(path = "/api/login", produces = MediaType.APPLICATION_JSON_VALUE)
  CurrentUser login(
      @Valid @RequestBody Login login, HttpServletRequest request, HttpServletResponse response) {
    if (!Passwords.fitBcrypt(login.password())) {
      throw SignInRefused.notValid();
    }
    var counted =
        limits.countPassword(login.username(), NetworkAddress.networkOf(request.getRemoteAddr()));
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
    limits.notWrong(counted);
    return sessionStart.start(result, request, response);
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
