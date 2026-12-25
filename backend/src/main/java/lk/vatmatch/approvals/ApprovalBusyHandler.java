package lk.vatmatch.approvals;

import lk.vatmatch.common.Problems;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** The answer 503 with Retry-After and the code BUSY (docs/api.yaml, response Busy). */
@RestControllerAdvice(basePackageClasses = ApprovalBusyHandler.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class ApprovalBusyHandler {

  @ExceptionHandler(ApprovalBusyException.class)
  ResponseEntity<ProblemDetail> busy(ApprovalBusyException exception) {
    ProblemDetail problem =
        Problems.of(
            HttpStatus.SERVICE_UNAVAILABLE,
            "BUSY",
            "Another import, approval or reset is still running. Wait a moment and try again.");
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .header(HttpHeaders.RETRY_AFTER, String.valueOf(exception.retryAfterSeconds()))
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(problem);
  }
}
