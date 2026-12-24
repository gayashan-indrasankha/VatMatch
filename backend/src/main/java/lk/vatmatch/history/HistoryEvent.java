package lk.vatmatch.history;

import java.time.OffsetDateTime;

/** The schema HistoryEvent of docs/api.yaml. */
public record HistoryEvent(
    long id,
    OffsetDateTime happenedAt,
    String actor,
    Action action,
    String summary,
    HistoryDetails details) {}
