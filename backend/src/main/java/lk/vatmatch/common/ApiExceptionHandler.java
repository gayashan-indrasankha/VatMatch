package lk.vatmatch.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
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

  /** Nothing was carried out, so there is nothing to keep: no event, no refusal row. */
  @ExceptionHandler(DemoFullException.class)
  ResponseEntity<ProblemDetail> demoFull(DemoFullException full) {
    HttpStatus status = HttpStatus.INSUFFICIENT_STORAGE;
    return ResponseEntity.status(status)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(Problems.of(status, "DEMO_FULL", full.getMessage()));
  }

  @ExceptionHandler(LockWaitEnded.class)
  ResponseEntity<ProblemDetail> busy() {
    HttpStatus status = HttpStatus.SERVICE_UNAVAILABLE;
    return ResponseEntity.status(status)
        .header(HttpHeaders.RETRY_AFTER, "10")
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(
            Problems.of(
                status,
                "BUSY",
                "Another import, approval or reset is still running. Wait a moment and try again."));
  }

  /** A body that the filter stopped reading is too large, not just badly written. */
  @Override
  protected ResponseEntity<Object> handleHttpMessageNotReadable(
      HttpMessageNotReadableException exception,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
      if (cause instanceof BodyLimitFilter.BodyTooLarge) {
        ProblemDetail problem =
            Problems.of(HttpStatus.CONTENT_TOO_LARGE, "TOO_LARGE", BodyLimitFilter.SENTENCE);
        return super.handleExceptionInternal(
            exception, problem, headers, HttpStatus.CONTENT_TOO_LARGE, request);
      }
      if (cause.getCause() == cause) {
        break;
      }
    }
    return super.handleHttpMessageNotReadable(exception, headers, status, request);
  }

  /** The body says nothing but that something broke. The log has the cause, without the request. */
  @ExceptionHandler(Exception.class)
  ResponseEntity<Object> unexpected(Exception exception, WebRequest request) throws Exception {
    // Spring Security answers these itself, with the codes NOT_SIGNED_IN and WRONG_ROLE.
    if (exception instanceof AccessDeniedException
        || exception instanceof AuthenticationException) {
      throw exception;
    }
    log.error("An unexpected error ended a request", LoggedErrors.withoutMessages(exception));
    HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
    ProblemDetail problem = Problems.of(status, "UNEXPECTED_ERROR", Problems.sentenceFor(status));
    return ResponseEntity.status(status)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(problem);
  }
}
