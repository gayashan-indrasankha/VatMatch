package lk.vatmatch.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.server.ResponseStatusException;

class ApiExceptionHandlerTest {

  private final ApiExceptionHandler handler = new ApiExceptionHandler();
  private final ServletWebRequest request = new ServletWebRequest(new MockHttpServletRequest());

  private ProblemDetail answer(Exception exception) throws Exception {
    return (ProblemDetail) handler.handleException(exception, request).getBody();
  }

  @Test
  @Tag("R17")
  void keepsTheCodeThatALaterTaskPutsInItsOwnProblem() throws Exception {
    ProblemDetail own = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Records changed.");
    own.setProperty("code", "RECORDS_CHANGED");

    ProblemDetail answered = answer(new ErrorResponseException(HttpStatus.CONFLICT, own, null));

    assertThat(answered.getProperties()).containsEntry("code", "RECORDS_CHANGED");
    assertThat(answered.getDetail()).isEqualTo("Records changed.");
    assertThat(answered.getStatus()).isEqualTo(409);
  }

  @Test
  @Tag("R17")
  void givesAProblemWithoutACodeTheCodeOfItsStatus() throws Exception {
    ProblemDetail answered = answer(new ResponseStatusException(HttpStatus.NOT_FOUND, "secret"));

    assertThat(answered.getProperties()).containsEntry("code", "NOT_FOUND");
    assertThat(answered.getDetail()).doesNotContain("secret");
  }

  @Test
  @Tag("T19")
  void stillAnswersWhenTwoExceptionsAreEachOthersCause() throws Exception {
    var first = new RuntimeException("first");
    var second = new RuntimeException("second");
    first.initCause(second);
    second.initCause(first);

    ProblemDetail answered = (ProblemDetail) handler.unexpected(first, request).getBody();

    assertThat(answered.getProperties()).containsEntry("code", "UNEXPECTED_ERROR");
  }
}
