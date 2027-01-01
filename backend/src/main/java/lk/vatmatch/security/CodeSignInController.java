package lk.vatmatch.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.util.Arrays;
import java.util.stream.Stream;
import lk.vatmatch.common.CurrentUser;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** POST /api/sign-in, /api/sign-in/code and /api/sign-in/resend (R23, R26). */
@RestController
class CodeSignInController {

  /** Not a session: only the two addresses below /api/sign-in get it and read it. */
  static final String COOKIE = "VATMATCH_SIGN_IN";

  /** The shape is the schema Credentials in docs/api.yaml. */
  record Credentials(
      @NotNull @Size(max = 254) String email, @NotNull @Size(max = 72) String password) {}

  /** The shape is the schema Code in docs/api.yaml. */
  record Code(@NotNull @Pattern(regexp = "[0-9]{6}") String code) {}

  private final CodeSignIn signIn;
  private final SessionStart sessionStart;

  CodeSignInController(CodeSignIn signIn, SessionStart sessionStart) {
    this.signIn = signIn;
    this.sessionStart = sessionStart;
  }

  @PostMapping(path = "/api/sign-in", produces = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.ACCEPTED)
  CodeSignIn.CodeSent password(
      @Valid @RequestBody Credentials typed,
      HttpServletRequest request,
      HttpServletResponse response) {
    // The database cannot hold the character zero, and BCrypt reads no more than 72 bytes.
    if (typed.email().indexOf(0) >= 0
        || typed.password().indexOf(0) >= 0
        || !Passwords.fitBcrypt(typed.password())) {
      throw SignInRefused.notValid();
    }
    var started =
        signIn.start(
            typed.email(),
            typed.password(),
            NetworkAddress.networkOf(request.getRemoteAddr()),
            request.getRemoteAddr());
    response.addHeader(HttpHeaders.SET_COOKIE, cookie(started.token()).build().toString());
    return started.answer();
  }

  @PostMapping(path = "/api/sign-in/code", produces = MediaType.APPLICATION_JSON_VALUE)
  CurrentUser code(
      @Valid @RequestBody Code typed, HttpServletRequest request, HttpServletResponse response) {
    Account account = signIn.submit(token(request), typed.code(), request.getRemoteAddr());
    account.eraseCredentials();
    CurrentUser user =
        sessionStart.start(
            UsernamePasswordAuthenticationToken.authenticated(
                account, null, account.getAuthorities()),
            request,
            response);
    response.addHeader(HttpHeaders.SET_COOKIE, cookie("").maxAge(Duration.ZERO).build().toString());
    return user;
  }

  @PostMapping(path = "/api/sign-in/resend", produces = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.ACCEPTED)
  CodeSignIn.CodeSent resend(HttpServletRequest request) {
    return signIn.resend(token(request));
  }

  private static ResponseCookie.ResponseCookieBuilder cookie(String value) {
    return ResponseCookie.from(COOKIE, value)
        .httpOnly(true)
        .secure(true)
        .sameSite("Strict")
        .path("/api/sign-in");
  }

  private static String token(HttpServletRequest request) {
    return Stream.ofNullable(request.getCookies())
        .flatMap(Arrays::stream)
        .filter(found -> found.getName().equals(COOKIE))
        .map(found -> found.getValue())
        .findFirst()
        .orElseThrow(SignInRefused::over);
  }
}
