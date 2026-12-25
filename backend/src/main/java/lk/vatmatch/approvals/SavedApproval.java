package lk.vatmatch.approvals;

import java.time.OffsetDateTime;

/** The schema Approval of docs/api.yaml. Money is text such as "1800.00". */
record SavedApproval(
    long id,
    int records,
    String net,
    String vat,
    int viewedRun,
    String approvedBy,
    OffsetDateTime approvedAt) {}
