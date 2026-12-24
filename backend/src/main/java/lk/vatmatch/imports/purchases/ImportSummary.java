package lk.vatmatch.imports.purchases;

import java.time.OffsetDateTime;

/** The schema Import of docs/api.yaml, for a purchase upload. */
public record ImportSummary(
    long id,
    String kind,
    String month,
    String fileName,
    int run,
    int added,
    int changed,
    int removed,
    int repeated,
    int rejected,
    int outsideMonth,
    String importedBy,
    OffsetDateTime importedAt) {}
