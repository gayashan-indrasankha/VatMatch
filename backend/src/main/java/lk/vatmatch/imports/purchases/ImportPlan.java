package lk.vatmatch.imports.purchases;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What an upload would do to one month. It is worked out in memory from the file and from the
 * records that exist, so it needs no database and can be shown to the preparer before anything is
 * saved (R2).
 *
 * @param added rows with a new record reference
 * @param changed rows that update an unapproved record
 * @param repeated rows that equal the saved record, so nothing happens
 * @param removals references of unapproved records that the new file no longer has
 * @param rejected every rejected row: bad rows, repeated references, and rows the saved records
 *     forbid
 * @param outsideMonth good rows dated in another month than the one chosen
 * @param supplierNames the name to show for each TIN. The last name in the file wins
 */
public record ImportPlan(
    List<PurchaseRow> added,
    List<PurchaseRow> changed,
    int repeated,
    List<String> removals,
    List<RowProblem> rejected,
    int outsideMonth,
    Map<String, String> supplierNames) {

  /**
   * @param existing at least the records of this month and the records whose reference is in the
   *     file
   */
  public static ImportPlan of(
      YearMonth month, PurchaseFile file, Collection<ExistingPurchase> existing) {
    Map<String, ExistingPurchase> byRef = new HashMap<>();
    existing.forEach(e -> byRef.put(e.recordRef(), e));

    var added = new ArrayList<PurchaseRow>();
    var changed = new ArrayList<PurchaseRow>();
    var rejected = new ArrayList<>(file.problems());
    var names = new LinkedHashMap<String, String>();
    int repeated = 0;
    int outside = 0;
    Set<String> seen = new HashSet<>();

    for (PurchaseRow row : file.rows()) {
      ExistingPurchase old = byRef.get(row.recordRef());
      if (old == null) {
        added.add(row);
      } else if (!old.claimMonth().equals(month)) {
        rejected.add(
            new RowProblem(
                row.line(),
                row.recordRef(),
                "record_ref " + row.recordRef() + " already belongs to " + old.claimMonth()));
        continue;
      } else if (same(old, row)) {
        repeated++;
      } else if (old.approved()) {
        rejected.add(
            new RowProblem(
                row.line(),
                row.recordRef(),
                "record_ref " + row.recordRef() + " is already approved and cannot change"));
        continue;
      } else {
        changed.add(row);
      }
      seen.add(row.recordRef());
      names.put(row.supplierTin(), row.supplierName());
      if (!YearMonth.from(row.invoiceDate()).equals(month)) {
        outside++;
      }
    }

    // A rejected row never counts as missing, so a typing mistake cannot remove a record.
    Set<String> rejectedRefs = new HashSet<>();
    file.problems().forEach(p -> rejectedRefs.add(p.recordRef()));
    rejected.forEach(p -> rejectedRefs.add(p.recordRef()));

    // A good row is one that is added, changed or repeated. If there are rows and none is good (for
    // example dates rewritten by a spreadsheet, or the file of another month), the month stays as
    // it is.
    boolean nothingGood =
        file.rowCount() > 0 && added.isEmpty() && changed.isEmpty() && repeated == 0;
    var removals = new ArrayList<String>();
    if (!nothingGood) {
      existing.stream()
          .filter(e -> e.claimMonth().equals(month) && !e.approved())
          .map(ExistingPurchase::recordRef)
          .filter(ref -> !seen.contains(ref) && !rejectedRefs.contains(ref))
          .sorted()
          .forEach(removals::add);
    }
    rejected.sort(Comparator.comparingInt(RowProblem::line));
    return new ImportPlan(
        List.copyOf(added),
        List.copyOf(changed),
        repeated,
        List.copyOf(removals),
        List.copyOf(rejected),
        outside,
        java.util.Collections.unmodifiableMap(names));
  }

  /** True when saving it would change no purchase record. */
  public boolean changesNothing() {
    return added.isEmpty() && changed.isEmpty() && removals.isEmpty();
  }

  private static boolean same(ExistingPurchase old, PurchaseRow row) {
    return old.supplierTin().equals(row.supplierTin())
        && old.invoiceNumber().equals(row.invoiceNumber())
        && old.invoiceDate().equals(row.invoiceDate())
        && old.net().compareTo(row.net()) == 0
        && old.vat().compareTo(row.vat()) == 0;
  }
}
