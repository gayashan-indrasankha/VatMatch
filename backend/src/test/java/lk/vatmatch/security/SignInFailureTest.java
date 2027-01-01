package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;

/** A person with the right password is not told it is wrong when the database is down (R17). */
@Tag("R17")
class SignInFailureTest {

  private final SignInController.Login login = new SignInController.Login("someone", "secret");

  private final AccessEvents events = mock(AccessEvents.class);

  private SignInController controllerThrowing(RuntimeException failure) {
    return new SignInController(
        attempt -> {
          throw failure;
        },
        null,
        null,
        new CookieCsrfTokenRepository(),
        null,
        events,
        new Mode(false));
  }

  @Test
  void doesNotCallABrokenAccountLookupAWrongPassword() {
    var controller =
        controllerThrowing(new InternalAuthenticationServiceException("database is down"));

    assertThatThrownBy(() ->
            controller.login(login, new MockHttpServletRequest(), new MockHttpServletResponse()))
        .isNotInstanceOf(org.springframework.security.core.AuthenticationException.class)
        .hasRootCauseInstanceOf(InternalAuthenticationServiceException.class);
    // Nobody failed to sign in: the server could not look.
    verifyNoInteractions(events);
  }

  @Test
  void stillAnswersAWrongPasswordAsWrong() {
    var controller = controllerThrowing(new BadCredentialsException("bad"));

    assertThatThrownBy(() ->
            controller.login(login, new MockHttpServletRequest(), new MockHttpServletResponse()))
        .isNotInstanceOf(IllegalStateException.class);
    assertThat(controller.wrongCredentials().getStatus()).isEqualTo(401);
    verify(events).add(AccessEvents.Kind.SIGN_IN_FAILED, null, "127.0.0.1");
  }
}
