package lk.vatmatch.runs;

import java.util.Set;

/**
 * A row of match_result as far as "did it change" needs it. Money is text with two decimals, so
 * records compare equal when the numbers are equal.
 */
record ResultRow(
    String result,
    String reason,
    String differs,
    Long invoiceId,
    String netLeft,
    String vatLeft,
    int couldBe,
    Set<Long> candidates) {}
