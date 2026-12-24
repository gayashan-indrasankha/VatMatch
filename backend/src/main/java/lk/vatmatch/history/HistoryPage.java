package lk.vatmatch.history;

import java.util.List;

/** The schema HistoryPage of docs/api.yaml. */
public record HistoryPage(int page, int size, long total, List<HistoryEvent> items) {}
