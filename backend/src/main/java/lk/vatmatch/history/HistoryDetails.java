package lk.vatmatch.history;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * The schema HistoryDetails of docs/api.yaml. Only the fields that belong to the action are set,
 * and the others are left out of the JSON. Money is text such as "1800.00".
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record HistoryDetails(
    Long importId,
    String month,
    String fileName,
    Integer run,
    Integer added,
    Integer changed,
    Integer removed,
    Integer repeated,
    Integer rejected,
    Integer creditNotes,
    List<ResultCount> results,
    String code,
    String recordRef,
    Decision decision,
    Long approvalId,
    Integer viewedRun,
    Integer records,
    String net,
    String vat,
    List<RefusedRecord> refused,
    Boolean automatic) {

  /** The result names of the contract, kept here because this package uses no other. */
  public enum Result {
    MATCHED,
    AMOUNT_DIFFERS,
    POSSIBLE_DUPLICATE,
    NOT_REPORTED,
    UNCLEAR
  }

  public enum Decision {
    ASKED_SUPPLIER,
    FIXING_OUR_BOOKS,
    NO_ACTION,
    OTHER
  }

  public enum Problem {
    REMOVED,
    ALREADY_APPROVED,
    CHANGED,
    NOT_MATCHED
  }

  public record ResultCount(Result result, int records) {}

  /** The record reference is null when the record was removed, and the contract says so. */
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record RefusedRecord(long id, String recordRef, Problem problem) {}

  /** The details of a refusal that only has a code, and a month when the request named one. */
  public static HistoryDetails refusal(String code, String month) {
    return new HistoryDetails(
        null, month, null, null, null, null, null, null, null, null, null, code, null, null, null,
        null, null, null, null, null, null);
  }

  /** The details of the reset that the application starts by itself. */
  static HistoryDetails automaticReset() {
    return new HistoryDetails(
        null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        null, null, null, null, null, true);
  }
}
