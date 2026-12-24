package lk.vatmatch.imports.purchases;

import java.util.List;

/**
 * What was read from a file.
 *
 * @param rowCount every row after the header, good or bad. Empty lines are not rows
 */
public record PurchaseFile(int rowCount, List<PurchaseRow> rows, List<RowProblem> problems) {}
