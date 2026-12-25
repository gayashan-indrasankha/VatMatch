package lk.vatmatch.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Every error of a controller leaves as a problem with a code. Spring's own handler already turns
 * its exceptions into a problem, and this class adds the code and a sentence that says nothing
 * about the inside of the server.
 */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception exception,
      Object body,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    // A later task may throw an exception whose body already has its own code, such as
    // RECORDS_CHANGED. Only a body without a code is replaced.
    if (exception instanceof ErrorResponse own
        && own.getBody().getProperties() != null
        && own.getBody().getProperties().containsKey("code")) {
      return super.handleExceptionInternal(exception, own.getBody(), headers, status, request);
    }
    ProblemDetail problem =
        Problems.of(status, Problems.codeFor(status), Problems.sentenceFor(status));
    return super.handleExceptionInternal(exception, problem, headers, status, request);
  }

  /** The body says nothing but that something broke. The log has the cause, without the request. */
  @ExceptionHandler(Exception.class)
  ResponseEntity<Object> unexpected(Exception exception, WebRequest request) throws Exception {
    // Spring Security answers these itself, with the codes NOT_SIGNED_IN and WRONG_ROLE.
    if (exception instanceof AccessDeniedException
        || exception instanceof AuthenticationException) {
      throw exception;
    }
    log.error("An unexpected error ended a request", withoutMessages(exception));
    HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
    ProblemDetail problem = Problems.of(status, "UNEXPECTED_ERROR", Problems.sentenceFor(status));
    return ResponseEntity.status(status)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(problem);
  }

  /**
   * A database error carries the value that broke a rule in its message, such as the "Detail: Key
   * (tin)=(...)" line. The log gets a copy of the chain that keeps only the class names and the
   * stack frames.
   */
  private static Throwable withoutMessages(Throwable original) {
    Throwable cause = original.getCause() == null ? null : withoutMessages(original.getCause());
    Throwable copy = new LoggedError(original.getClass().getName(), cause);
    copy.setStackTrace(original.getStackTrace());
    return copy;
  }

  /** Its only text is the class name of the exception that it stands for. */
  private static final class LoggedError extends RuntimeException {
    LoggedError(String kind, Throwable cause) {
      super(kind, cause, false, true);
    }

    @Override
    public String toString() {
      return getMessage();
    }
  }
}
