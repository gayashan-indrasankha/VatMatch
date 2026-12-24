package lk.vatmatch.imports.documents;

import java.util.List;

/**
 * What was read from one upload.
 *
 * @param fileCount every file that was looked at, good or bad
 */
public record DocumentUpload(
    int fileCount, List<SupplierDocument> documents, List<DocumentProblem> problems) {}
