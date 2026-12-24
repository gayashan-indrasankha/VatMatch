package lk.vatmatch.history;

import java.time.OffsetDateTime;
import java.util.Map;

/** The schema HistoryEvent of docs/api.yaml. */
public record HistoryEvent(
    long id,
    OffsetDateTime happenedAt,
    String actor,
    Action action,
    String summary,
    Map<String, Object> details) {}
