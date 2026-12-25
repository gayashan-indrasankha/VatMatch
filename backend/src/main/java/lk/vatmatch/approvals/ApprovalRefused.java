package lk.vatmatch.approvals;

import java.util.List;
import lk.vatmatch.history.HistoryDetails.RefusedRecord;
import org.springframework.http.HttpStatus;

/**
 * An approval that must not happen. Thrown inside the transaction, so that it is undone, and turned
 * into an answer and a history event by the controller after the transaction has ended.
 */
class ApprovalRefused extends RuntimeException {

  private final HttpStatus status;
  private final String code;
  private final int currentRun;
  private final List<RefusedRecord> records;

  ApprovalRefused(
      HttpStatus status, String code, String message, int currentRun, List<RefusedRecord> records) {
    super(message);
    this.status = status;
    this.code = code;
    this.currentRun = currentRun;
    this.records = records;
  }

  HttpStatus status() {
    return status;
  }

  String code() {
    return code;
  }

  int currentRun() {
    return currentRun;
  }

  /** Only the answer RECORDS_CHANGED has records. */
  List<RefusedRecord> records() {
    return records;
  }
}
