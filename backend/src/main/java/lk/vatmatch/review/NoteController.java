package lk.vatmatch.review;

import java.time.OffsetDateTime;
import java.util.List;
import lk.vatmatch.common.DemoCapacity;
import lk.vatmatch.common.Problems;
import lk.vatmatch.common.SignedIn;
import lk.vatmatch.history.Action;
import lk.vatmatch.history.History;
import lk.vatmatch.history.HistoryDetails;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * POST /api/records/{id}/notes (operationId addNote, R21). A note records what a person decided and
 * never touches match_result or purchase. It takes no company lock, because design.md gives that
 * lock to imports, approvals and resets only. One INSERT ... SELECT reads the run, the record and
 * its result in a single statement, so they come from one moment, and the note is saved only for a
 * record that is not Matched.
 */
@RestController
class NoteController {

  /** The schema NewNote. The fields can be null here, so that we answer with a code. */
  record NewNote(Decision decision, String note) {}

  private record Saved(String recordRef, OffsetDateTime at) {}

  private static final int LONGEST_NOTE = 500;

  private final JdbcTemplate jdbc;
  private final History history;
  private final SignedIn signedIn;
  private final DemoCapacity capacity;

  NoteController(JdbcTemplate jdbc, History history, SignedIn signedIn, DemoCapacity capacity) {
    this.jdbc = jdbc;
    this.history = history;
    this.signedIn = signedIn;
    this.capacity = capacity;
  }

  @Transactional
  @PostMapping(
      value = "/api/records/{id}/notes",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  RecordDetailController.Note add(@PathVariable long id, @RequestBody NewNote request) {
    // The company lock comes first, as for an import, and then the limits of the demo.
    capacity.lockAndRequireRoomForANote(id);
    Decision decision = request.decision();
    if (decision == null) {
      throw Months.bad();
    }
    String note = note(decision, request.note());
    if (id < 1) {
      throw Months.bad();
    }
    String user = signedIn.require().username();

    // on_run is the run that the writer could see. If an import changes the result later, the
    // result's changed_in_run is higher, and the note says that the result changed since.
    List<Saved> written =
        jdbc.query(
            "INSERT INTO review_note (record_ref, decision, note, on_run, written_by)"
                + " SELECT p.record_ref, ?, ?, c.current_run, u.id"
                + " FROM purchase p JOIN match_result m ON m.purchase_id = p.id"
                + " CROSS JOIN company c CROSS JOIN app_user u"
                + " WHERE p.id = ? AND m.result <> 'MATCHED' AND u.username = ?"
                + " RETURNING record_ref, written_at",
            (rs, n) ->
                new Saved(
                    rs.getString("record_ref"), rs.getObject("written_at", OffsetDateTime.class)),
            decision.name(),
            note,
            id,
            user);
    if (written.isEmpty()) {
      Boolean exists =
          jdbc.queryForObject(
              "SELECT EXISTS (SELECT 1 FROM purchase WHERE id = ?)", Boolean.class, id);
      if (!Boolean.TRUE.equals(exists)) {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND);
      }
      throw new ErrorResponseException(
          HttpStatus.CONFLICT,
          Problems.of(
              HttpStatus.CONFLICT,
              "NOT_A_MISMATCH",
              "This record is Matched, so there is nothing to decide about it."),
          null);
    }

    history.record(
        Action.NOTE_WRITTEN,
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
            null,
            written.get(0).recordRef(),
            HistoryDetails.Decision.valueOf(decision.name()),
            null,
            null,
            null,
            null,
            null,
            null,
            null));
    return new RecordDetailController.Note(decision, note, user, written.get(0).at(), false);
  }

  /** At most 500 characters as the contract counts them, and a comment that says something. */
  private static String note(Decision decision, String note) {
    if (note == null) {
      if (decision == Decision.OTHER) {
        throw Months.bad();
      }
      return null;
    }
    if (note.isBlank()
        || note.indexOf('\u0000') >= 0
        || note.codePointCount(0, note.length()) > LONGEST_NOTE) {
      throw Months.bad();
    }
    return note;
  }
}
