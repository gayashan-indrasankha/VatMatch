package lk.vatmatch.history;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

/** GET /api/history: who did what and when, newest first. Both roles may read it. */
@RestController
class HistoryController {

  private final JdbcTemplate jdbc;
  private final JsonMapper json;

  HistoryController(JdbcTemplate jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  @GetMapping(value = "/api/history", produces = "application/json")
  HistoryPage list(
      @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
    if (page < 0 || size < 1 || size > 200) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }
    Long total = jdbc.queryForObject("SELECT count(*) FROM audit_event", Long.class);
    // The id grows with each event and is unique, so it orders them even within one millisecond.
    List<HistoryEvent> items =
        jdbc.query(
            "SELECT id, happened_at, actor, action, details::text AS details FROM audit_event"
                + " ORDER BY id DESC LIMIT ? OFFSET ?",
            (rs, row) -> {
              Action action = Action.valueOf(rs.getString("action"));
              String actor = rs.getString("actor");
              HistoryDetails details =
                  json.readValue(rs.getString("details"), HistoryDetails.class);
              return new HistoryEvent(
                  rs.getLong("id"),
                  rs.getObject("happened_at", java.time.OffsetDateTime.class),
                  actor,
                  action,
                  Summaries.of(actor, action, details),
                  details);
            },
            size,
            (long) page * size);
    return new HistoryPage(page, size, total == null ? 0 : total, items);
  }
}
