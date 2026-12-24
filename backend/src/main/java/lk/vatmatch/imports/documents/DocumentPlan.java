package lk.vatmatch.imports.documents;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What an upload does to what is saved: which documents are new, how many were seen before, and
 * which files are rejected. A document that was saved before is never changed. It is ignored if the
 * file says the same, and rejected if it does not (design.md "Supplier documents (R3, R4, R5)").
 *
 * @param added the documents to save
 * @param repeated files that say the same as a saved document or as another file of this upload
 * @param rejected every file that is rejected alone, with the reason
 * @param supplierNames the supplier names to show, the last one read for each TIN
 */
record DocumentPlan(
    List<SupplierDocument> added,
    int repeated,
    List<DocumentProblem> rejected,
    Map<String, String> supplierNames) {

  static DocumentPlan of(DocumentUpload upload, List<ExistingDocument> existing) {
    Map<String, ExistingDocument> saved = new LinkedHashMap<>();
    existing.forEach(e -> saved.put(e.key(), e));

    var added = new ArrayList<SupplierDocument>();
    var rejected = new ArrayList<>(upload.problems());
    var names = new LinkedHashMap<String, String>();
    // Every file is kept, collapsed into an identical one, or a problem. The reader says which.
    int repeated = upload.fileCount() - upload.documents().size() - upload.problems().size();
    for (SupplierDocument document : upload.documents()) {
      ExistingDocument before = saved.get(document.key());
      if (before == null) {
        added.add(document);
      } else if (before.sameContentAs(document)) {
        repeated++;
      } else {
        // Every identical file folded into this one says the same wrong thing, so all are rejected.
        List<String> same = upload.collapsed().getOrDefault(document.key(), List.of());
        repeated -= same.size();
        for (String name : concat(document.fileName(), same)) {
          rejected.add(
              new DocumentProblem(
                  name, "This supplier, type and number were received before with other contents"));
        }
        continue;
      }
      names.put(document.supplierTin(), document.supplierName());
    }
    return new DocumentPlan(List.copyOf(added), repeated, List.copyOf(rejected), Map.copyOf(names));
  }

  private static List<String> concat(String first, List<String> more) {
    var all = new ArrayList<String>();
    all.add(first);
    all.addAll(more);
    return all;
  }

  int creditNotes() {
    return (int) added.stream().filter(d -> d.type() == DocumentType.CREDIT_NOTE).count();
  }
}
