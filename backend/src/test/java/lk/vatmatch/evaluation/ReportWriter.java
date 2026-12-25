package lk.vatmatch.evaluation;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lk.vatmatch.demo.generator.CaseKind;
import lk.vatmatch.demo.generator.Profile;
import lk.vatmatch.matching.Reason;
import lk.vatmatch.matching.Result;

/** Writes the numbers as a page for people and as JSON for programs. Only whole numbers go in. */
final class ReportWriter {

  /** Where the numbers were made. */
  record Origin(String commit, String java, String computer) {}

  private static final Map<Result, String> RESULT_NAMES =
      Map.of(
          Result.MATCHED, "Matched",
          Result.AMOUNT_DIFFERS, "Amount differs",
          Result.POSSIBLE_DUPLICATE, "Possible duplicate",
          Result.UNCLEAR, "Unclear",
          Result.NOT_REPORTED, "Not reported or nothing found");

  private static final Map<Profile, String> COLUMN_NAMES =
      Map.of(
          Profile.CLEAN, "Clean",
          Profile.TYPICAL, "Typical",
          Profile.MESSY, "Messy",
          Profile.VERY_MESSY, "Very messy");

  private static final Map<CaseKind, String> CASE_NAMES =
      Map.of(
          CaseKind.SAME_NUMBER, "Same number",
          CaseKind.WRITTEN_DIFFERENTLY, "Written differently",
          CaseKind.SHORTENED, "Shortened",
          CaseKind.ONE_SLIP, "One slip",
          CaseKind.TWO_SLIPS_OR_UNRELATED, "Two slips or unrelated",
          CaseKind.WRONG_AMOUNT, "Wrong net, VAT or both",
          CaseKind.CREDIT_NOTE_NOT_DEDUCTED, "Credit note not deducted",
          CaseKind.ENTERED_TWICE, "Entered twice",
          CaseKind.WRONG_SUPPLIER, "Under the wrong supplier",
          CaseKind.NOT_REPORTED, "Not reported by the supplier");

  private ReportWriter() {}

  static String percent(double share) {
    return String.format(Locale.ROOT, "%.3f%%", share * 100);
  }

  static String percent2(double share) {
    return String.format(Locale.ROOT, "%.2f%%", share * 100);
  }

  /** The one number of each method that Q1 and Q2 look at, and the verdict of this run. */
  static String markdown(Evaluation.Result run, Origin origin, boolean finalRun) {
    StringBuilder md = new StringBuilder();
    String vat = run.methods().get(run.methods().size() - 1);
    Counts v = run.all().get(vat);
    double limit = Stats.upperLimit95(v.wrong, v.automatic);
    md.append("# Matching evaluation\n\n");
    md.append(
        finalRun
            ? "This is the final run.\n\n"
            : "This is a run on building or trial seeds. It is not the final run.\n\n");
    md.append("| | |\n|---|---|\n");
    md.append("| Commit | ").append(origin.commit()).append(" |\n");
    md.append("| Plan | ").append(run.plan().name()).append(" |\n");
    md.append("| Records | ").append(v.records).append(" |\n");
    md.append("| Java | ").append(origin.java()).append(" |\n");
    md.append("| Computer | ").append(origin.computer()).append(" |\n\n");

    md.append("## Q1 and Q2, all months together\n\n");
    md.append("| | Measured | Asked | Met |\n|---|---|---|---|\n");
    md.append("| Q1 wrong matches | ")
        .append(v.wrong)
        .append(" in ")
        .append(v.automatic)
        .append(" automatic matches, ")
        .append(percent(v.wrongRate()))
        .append(" | at most 0.100% | ")
        .append(v.wrongRate() <= 0.001 ? "yes" : "no")
        .append(" |\n");
    md.append("| Q1 highest real rate that fits (95%) | ")
        .append(percent(limit))
        .append(" | at most 0.100% | ")
        .append(limit <= 0.001 ? "yes" : "no")
        .append(" |\n");
    md.append("| Second recall, not asked, with the hard case in the denominator | ")
        .append(v.matchFound + v.hardMatchedRight)
        .append(" of ")
        .append(v.matchRecords + v.hardRecords)
        .append(", ")
        .append(percent2(v.recallWithHardCase()))
        .append(" | none | not applicable |\n");
    md.append("| Q2 recall | ")
        .append(v.matchFound)
        .append(" of ")
        .append(v.matchRecords)
        .append(", ")
        .append(percent2(v.recall()))
        .append(" | at least 97% | ")
        .append(v.recall() >= 0.97 ? "yes" : "no")
        .append(" |\n\n");

    md.append("## All four methods, all months together\n\n");
    table(md, run.methods(), run.all());

    for (Profile profile : Profile.values()) {
      md.append("\n## Column ").append(COLUMN_NAMES.get(profile)).append("\n\n");
      table(md, run.methods(), run.columns().get(profile));
    }

    md.append("\n## Results for each case\n\n");
    md.append("The number of records of each case that got each result, all months together.\n");
    for (String method : run.methods()) {
      md.append("\n### ").append(method).append("\n\n| Case | Records |");
      for (Result r : Result.values()) {
        md.append(' ').append(RESULT_NAMES.get(r)).append(" |");
      }
      md.append(" Matched wrongly |\n|---|---|---|---|---|---|---|---|\n");
      Counts c = run.all().get(method);
      for (CaseKind kind : CaseKind.values()) {
        long total = 0;
        for (long n : c.byCase[kind.ordinal()]) {
          total += n;
        }
        md.append("| ").append(CASE_NAMES.get(kind)).append(" | ").append(total).append(" |");
        for (Result r : Result.values()) {
          md.append(' ').append(c.byCase[kind.ordinal()][r.ordinal()]).append(" |");
        }
        md.append(' ').append(c.wrongByCase[kind.ordinal()]).append(" |\n");
      }
    }

    md.append("\n## The hard case: two slips or an unrelated number\n\n");
    md.append(
        "| Method | Records | Matched right | Matched wrong | Unclear, right invoice suggested | Unclear, not suggested | Other result | Recall that counts them too |\n");
    md.append("|---|---|---|---|---|---|---|---|\n");
    for (String method : run.methods()) {
      Counts c = run.all().get(method);
      md.append("| ")
          .append(method)
          .append(" | ")
          .append(c.hardRecords)
          .append(" | ")
          .append(c.hardMatchedRight)
          .append(" | ")
          .append(c.hardMatchedWrong)
          .append(" | ")
          .append(c.hardSuggestedRight)
          .append(" | ")
          .append(c.hardUnclearWithoutIt)
          .append(" | ")
          .append(c.hardOther)
          .append(" | ")
          .append(percent2(c.recallWithHardCase()))
          .append(" |\n");
    }

    md.append("\n## Entered twice\n\n");
    md.append("Pairs where one record is matched and the other is a Possible duplicate.\n\n");
    md.append("| Method | Pairs | One matched, one duplicate |\n|---|---|---|\n");
    for (String method : run.methods()) {
      Counts c = run.all().get(method);
      md.append("| ")
          .append(method)
          .append(" | ")
          .append(c.pairs)
          .append(" | ")
          .append(c.pairsOneMatchedOneDuplicate)
          .append(" |\n");
    }

    md.append("\n## Wrong matches of VatMatch's rules, for each reason\n\n");
    md.append("| Reason | Wrong matches |\n|---|---|\n");
    for (Reason reason : Reason.values()) {
      if (reason.result() == Result.MATCHED) {
        md.append("| ")
            .append(reason)
            .append(" | ")
            .append(v.wrongByReason[reason.ordinal()])
            .append(" |\n");
      }
    }
    md.append(
        "\nMISTYPED_NUMBER is round 3 of docs/design.md: a record with a number one slip away from a real invoice, with amounts within Rs 1.00. The design says that one slip is weak evidence. A record that the supplier did not report can be matched this way to another invoice, and this is the known weakness of the rules.\n");

    Invariants i = run.invariants();
    md.append("\n## Always true, for VatMatch's rules\n\n");
    md.append("| Check | Breaks found in ").append(i.months).append(" months |\n|---|---|\n");
    md.append("| One result for each record | ").append(i.recordsWithoutOneResult).append(" |\n");
    md.append("| No invoice matched twice | ").append(i.invoicesUsedTwice).append(" |\n");
    md.append("| The same answer in any order | ")
        .append(i.monthsWithAnotherAnswerInAnotherOrder)
        .append(" |\n");
    md.append("| Approving half changes nothing else | ")
        .append(i.monthsWhereApprovingHalfChangedAnother)
        .append(" |\n");
    for (String example : i.examples) {
      md.append("\n").append(example).append("\n");
    }

    md.append("\n## How to read this\n\n");
    md.append("- All methods compare with the amounts left on the invoice after credit notes.\n");
    md.append(
        "- A match to the invoice of the right answer is correct for the cases Same number, Written differently, Shortened, One slip, Two slips or unrelated, and Entered twice. Every other automatic match is wrong.\n");
    md.append(
        "- Recall counts only the records whose right answer is a match. The column about the hard case also counts the records where a person decides.\n");
    md.append(
        "- Records entered twice are in neither recall. Their right answer is one match and one Possible duplicate, and the section Entered twice shows them.\n");
    md.append(
        "- In the second recall a correct suggestion does not count as found. Only an automatic match to the right invoice does. How often the right invoice was suggested is in the hard-case table.\n");
    md.append(
        "- The calendar month goes round the year over the 64 months, one month after the other, starting in January 2026.\n");
    md.append(
        "- The 95% limit is the exact one-sided limit for the number of wrong matches that were seen.\n");
    md.append(
        "- These rates of mistakes are made up by a generator. They compare methods and do not predict any real company.\n");
    return md.toString();
  }

  private static void table(StringBuilder md, List<String> methods, Map<String, Counts> counts) {
    md.append(
        "| Method | Automatic | Correct | Wrong | Wrong rate | Highest real rate (95%) | Recall | Recall that counts the hard case too | Unclear | Amount differs | Possible duplicate | Nothing found |\n");
    md.append("|---|---|---|---|---|---|---|---|---|---|---|---|\n");
    for (String method : methods) {
      Counts c = counts.get(method);
      md.append("| ")
          .append(method)
          .append(" | ")
          .append(c.automatic)
          .append(" | ")
          .append(c.correct)
          .append(" | ")
          .append(c.wrong)
          .append(" | ")
          .append(percent(c.wrongRate()))
          .append(" | ")
          .append(percent(Stats.upperLimit95(c.wrong, c.automatic)))
          .append(" | ")
          .append(percent2(c.recall()))
          .append(" | ")
          .append(percent2(c.recallWithHardCase()))
          .append(" | ")
          .append(c.count(Result.UNCLEAR))
          .append(" | ")
          .append(c.count(Result.AMOUNT_DIFFERS))
          .append(" | ")
          .append(c.count(Result.POSSIBLE_DUPLICATE))
          .append(" | ")
          .append(c.count(Result.NOT_REPORTED))
          .append(" |\n");
    }
  }

  /** Only counts, so a second run gives the same text apart from the origin. */
  static String json(Evaluation.Result run, Origin origin) {
    StringBuilder j = new StringBuilder("{\n");
    j.append("  \"commit\": ").append(quote(origin.commit())).append(",\n");
    j.append("  \"java\": ").append(quote(origin.java())).append(",\n");
    j.append("  \"computer\": ").append(quote(origin.computer())).append(",\n");
    j.append("  \"plan\": ").append(quote(run.plan().name())).append(",\n");
    j.append("  \"firstSeed\": ").append(run.plan().months().get(0).seed()).append(",\n");
    j.append("  \"months\": ").append(run.plan().months().size()).append(",\n");
    j.append("  \"all\": ").append(methods(run, run.all(), "  ")).append(",\n");
    j.append("  \"columns\": {\n");
    Profile[] profiles = Profile.values();
    for (int p = 0; p < profiles.length; p++) {
      j.append("    ")
          .append(quote(profiles[p].name()))
          .append(": ")
          .append(methods(run, run.columns().get(profiles[p]), "    "))
          .append(p < profiles.length - 1 ? ",\n" : "\n");
    }
    j.append("  },\n");
    Invariants i = run.invariants();
    j.append("  \"alwaysTrue\": {\"months\": ")
        .append(i.months)
        .append(", \"recordsWithoutOneResult\": ")
        .append(i.recordsWithoutOneResult)
        .append(", \"invoicesUsedTwice\": ")
        .append(i.invoicesUsedTwice)
        .append(", \"monthsWithAnotherAnswerInAnotherOrder\": ")
        .append(i.monthsWithAnotherAnswerInAnotherOrder)
        .append(", \"monthsWhereApprovingHalfChangedAnother\": ")
        .append(i.monthsWhereApprovingHalfChangedAnother)
        .append("}\n}\n");
    return j.toString();
  }

  /** The counts of every method, without the origin, to compare two runs. */
  static String countsOnly(Evaluation.Result run) {
    return json(run, new Origin("", "", ""));
  }

  private static String methods(Evaluation.Result run, Map<String, Counts> counts, String indent) {
    StringBuilder j = new StringBuilder("{\n");
    List<String> names = run.methods();
    for (int m = 0; m < names.size(); m++) {
      Counts c = counts.get(names.get(m));
      j.append(indent)
          .append("  ")
          .append(quote(names.get(m)))
          .append(": {")
          .append("\"records\": ")
          .append(c.records)
          .append(", \"automatic\": ")
          .append(c.automatic)
          .append(", \"correct\": ")
          .append(c.correct)
          .append(", \"wrong\": ")
          .append(c.wrong)
          .append(", \"matchRecords\": ")
          .append(c.matchRecords)
          .append(", \"matchFound\": ")
          .append(c.matchFound)
          .append(", \"hardRecords\": ")
          .append(c.hardRecords)
          .append(", \"hardMatchedRight\": ")
          .append(c.hardMatchedRight)
          .append(", \"hardMatchedWrong\": ")
          .append(c.hardMatchedWrong)
          .append(", \"hardSuggestedRight\": ")
          .append(c.hardSuggestedRight)
          .append(", \"hardUnclearWithoutIt\": ")
          .append(c.hardUnclearWithoutIt)
          .append(", \"hardOther\": ")
          .append(c.hardOther)
          .append(", \"pairs\": ")
          .append(c.pairs)
          .append(", \"pairsOneMatchedOneDuplicate\": ")
          .append(c.pairsOneMatchedOneDuplicate);
      for (Result r : Result.values()) {
        j.append(", ").append(quote(r.name())).append(": ").append(c.count(r));
      }
      j.append(", \"wrongByReason\": {");
      Reason[] reasons = Reason.values();
      for (int r = 0; r < reasons.length; r++) {
        j.append(quote(reasons[r].name()))
            .append(": ")
            .append(c.wrongByReason[r])
            .append(r < reasons.length - 1 ? ", " : "");
      }
      j.append("}, \"byCase\": {");
      CaseKind[] kinds = CaseKind.values();
      for (int k = 0; k < kinds.length; k++) {
        j.append(quote(kinds[k].name())).append(": {");
        Result[] results = Result.values();
        for (int r = 0; r < results.length; r++) {
          j.append(quote(results[r].name())).append(": ").append(c.byCase[k][r]).append(", ");
        }
        j.append("\"WRONG\": ")
            .append(c.wrongByCase[k])
            .append("}")
            .append(k < kinds.length - 1 ? ", " : "");
      }
      j.append("}}").append(m < names.size() - 1 ? ",\n" : "\n");
    }
    return j.append(indent).append("}").toString();
  }

  private static String quote(String text) {
    return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
  }

  static void write(Path directory, String md, String json) throws IOException {
    Files.createDirectories(directory);
    Files.writeString(directory.resolve("matching.md"), md, StandardCharsets.UTF_8);
    Files.writeString(directory.resolve("matching.json"), json, StandardCharsets.UTF_8);
  }
}
