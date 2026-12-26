package lk.vatmatch.approvals;

import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import lk.vatmatch.common.DemoCapacity;
import lk.vatmatch.common.LoggedErrors;
import lk.vatmatch.common.Problems;
import lk.vatmatch.history.Action;
import lk.vatmatch.history.History;
import lk.vatmatch.history.HistoryDetails;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /api/approvals (operationId approve). It holds no transaction. The approval has its own, and
 * the history event of a refusal is written after that one has ended and let go of the lock.
 */
@RestController
class ApprovalController {

  private static final Logger log = LoggerFactory.getLogger(ApprovalController.class);
  private static final int MOST_RECORDS = 5000;

  /** The schema ApprovalRequest. The fields can be null here, so that we answer with a code. */
  record ApprovalRequest(Integer viewedRun, List<Long> recordIds) {}

  private final Approvals approvals;
  private final History history;
  private final DemoCapacity capacity;
  private final lk.vatmatch.common.SignedIn signedIn;

  ApprovalController(
      Approvals approvals,
      History history,
      lk.vatmatch.common.SignedIn signedIn,
      DemoCapacity capacity) {
    this.approvals = approvals;
    this.history = history;
    this.capacity = capacity;
    this.signedIn = signedIn;
  }

  @ApiResponses({
    @ApiResponse(
        responseCode = "201",
        description = "Approved",
        content = @Content(schema = @Schema(implementation = SavedApproval.class))),
    @ApiResponse(
        responseCode = "200",
        description = "Already approved with the same key",
        content = @Content(schema = @Schema(implementation = SavedApproval.class)))
  })
  @PostMapping(path = "/api/approvals", produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<SavedApproval> approve(
      @RequestHeader("Idempotency-Key") String keyText, @RequestBody ApprovalRequest request) {
    Integer viewedRun = request.viewedRun();
    List<Long> ids = request.recordIds();
    int selected = ids == null ? 0 : ids.size();
    UUID key = parse(keyText);
    // Before anything is judged, so a refused request leaves no event. A key that was used before
    // gets its first answer.
    capacity.requireRoomForAnApproval(key);
    try {
      if (key == null) {
        throw invalid("The Idempotency-Key must be a UUID.");
      }
      if (viewedRun == null || viewedRun < 1) {
        throw invalid("viewedRun must be 1 or more.");
      }
      if (ids == null || ids.isEmpty() || ids.size() > MOST_RECORDS) {
        throw invalid("Select between 1 and " + MOST_RECORDS + " records.");
      }
      if (ids.contains(null) || new HashSet<>(ids).size() != ids.size()) {
        throw invalid("Each record can be selected only once.");
      }
      Approvals.Outcome outcome =
          approvals.approve(signedIn.require().username(), key, viewedRun, ids);
      return ResponseEntity.status(outcome.created() ? HttpStatus.CREATED : HttpStatus.OK)
          .body(outcome.approval());
    } catch (ApprovalRefused refused) {
      refuse(refused, viewedRun, selected);
      ProblemDetail body = Problems.of(refused.status(), refused.code(), refused.getMessage());
      if (refused.code().equals("RECORDS_CHANGED")) {
        body.setProperty("currentRun", refused.currentRun());
        body.setProperty("records", refused.records());
      }
      throw new ErrorResponseException(refused.status(), body, null);
    }
  }

  private static ApprovalRefused invalid(String text) {
    return new ApprovalRefused(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", text, 0, List.of());
  }

  private static UUID parse(String text) {
    try {
      return UUID.fromString(text);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  /** The contract keeps the first 20 refused records in the history, however many were refused. */
  private static final int HISTORY_REFUSED = 20;

  /** Written after the approval's transaction has ended, so it holds no lock and survives it. */
  private void refuse(ApprovalRefused refused, Integer viewedRun, int selected) {
    try {
      history.recordRefusal(
          Action.APPROVAL_REFUSED,
          new HistoryDetails(
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              refused.code(),
              null,
              null,
              null,
              viewedRun,
              selected,
              null,
              null,
              refused.records().isEmpty()
                  ? null
                  : refused
                      .records()
                      .subList(0, Math.min(refused.records().size(), HISTORY_REFUSED)),
              null));
    } catch (RuntimeException e) {
      log.error(
          "The history event of a refused approval could not be saved",
          LoggedErrors.withoutMessages(e));
    }
  }
}
