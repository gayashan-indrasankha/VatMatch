package lk.vatmatch.imports.documents;

import java.util.List;
import java.util.Map;

/**
 * What was read from one upload.
 *
 * @param fileCount every file that was looked at, good or bad
 * @param collapsed for each kept document (by its key), the names of the identical files that were
 *     folded into it, so a later check can still name every file
 */
public record DocumentUpload(
    int fileCount,
    List<SupplierDocument> documents,
    List<DocumentProblem> problems,
    Map<String, List<String>> collapsed) {}
