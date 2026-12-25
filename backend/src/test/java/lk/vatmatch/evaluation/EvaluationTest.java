package lk.vatmatch.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lk.vatmatch.demo.generator.GeneratedMonth;
import lk.vatmatch.demo.generator.MonthGenerator;
import lk.vatmatch.demo.generator.Profile;
import lk.vatmatch.demo.generator.RightAnswer;
import lk.vatmatch.matching.InvoiceLine;
import lk.vatmatch.matching.PurchaseLine;
import lk.vatmatch.matching.Result;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The small evaluation of every build, from "Matching evaluation" in docs/quality.md. It fails
 * above 3 wrong matches in 1,000 or below 95% recall, over its 8 months together.
 */
class EvaluationTest {

  private static final Plan.Month ONE =
      new Plan.Month(3, YearMonth.of(2026, 9), 600, Profile.MESSY);

  /** The limits of the small evaluation. They are wider than Q1 and Q2. */
  static boolean withinSmallLimits(Counts c) {
    return c.wrong * 1000 <= 3 * c.automatic && c.recall() >= 0.95;
  }

  @Test
  @Tag("Q1")
  @Tag("Q2")
  void keepsVatMatchWithinTheLimitsOfTheSmallEvaluation() {
    Evaluation.Result run = Evaluation.run(Plan.small(), Evaluation.allFour());

    Counts v = run.all().get("VatMatch's rules");
    assertThat(v.automatic).isPositive();
    assertThat(v.wrong * 1000)
        .as("wrong matches in 1,000 automatic ones: %d of %d", v.wrong, v.automatic)
        .isLessThanOrEqualTo(3 * v.automatic);
    assertThat(v.recall())
        .as("recall %d of %d", v.matchFound, v.matchRecords)
        .isGreaterThanOrEqualTo(0.95);
  }

  @Test
  @Tag("Q6")
  void holdsTheFourAlwaysTrueChecksForVatMatch() {
    Evaluation.Result run = Evaluation.run(Plan.small(), Evaluation.allFour());

    assertThat(run.invariants().months).isEqualTo(8);
    assertThat(run.invariants().examples).isEmpty();
    assertThat(run.invariants().allHold()).isTrue();
  }

  @Test
  @Tag("Q6")
  void givesTheSameCountsOnASecondRun() {
    String first = ReportWriter.countsOnly(Evaluation.run(Plan.small(), Evaluation.allFour()));
    String second = ReportWriter.countsOnly(Evaluation.run(Plan.small(), Evaluation.allFour()));

    assertThat(second).isEqualTo(first);
    assertThat(first).contains("\"MATCHED\"");
  }

  @Test
  @Tag("Q6")
  void giveAllFourMethodsExactlyTheSameData() {
    List<List<PurchaseLine>> recordsSeen = new ArrayList<>();
    List<List<InvoiceLine>> invoicesSeen = new ArrayList<>();
    List<Method> spies = new ArrayList<>();
    for (Method method : Evaluation.allFour()) {
      spies.add(
          new Method() {
            @Override
            public String name() {
              return method.name();
            }

            @Override
            public Map<Long, Verdict> run(List<PurchaseLine> records, List<InvoiceLine> invoices) {
              recordsSeen.add(records);
              invoicesSeen.add(invoices);
              return method.run(records, invoices);
            }
          });
    }

    Evaluation.run(new Plan("one month", List.of(ONE)), spies);

    assertThat(recordsSeen).hasSize(4);
    for (int i = 1; i < 4; i++) {
      assertThat(recordsSeen.get(i)).isSameAs(recordsSeen.get(0));
      assertThat(invoicesSeen.get(i)).isSameAs(invoicesSeen.get(0));
    }
    MonthData fresh =
        MonthData.of(
            MonthGenerator.generate(ONE.seed(), ONE.month(), ONE.records(), ONE.profile()));
    assertThat(recordsSeen.get(0)).isEqualTo(fresh.records());
    assertThat(invoicesSeen.get(0)).isEqualTo(fresh.invoices());
  }

  @Test
  @Tag("Q6")
  void takesCreditNotesOffTheInvoicesAllMethodsSee() {
    GeneratedMonth month = MonthGenerator.generate(3, YearMonth.of(2026, 9), 600, Profile.MESSY);
    MonthData data = MonthData.of(month);

    long credited = month.documents().stream().filter(d -> d.creditNote()).count();
    long reduced =
        data.invoices().stream().filter(i -> i.netLeft().compareTo(i.net()) != 0).count();
    assertThat(credited).isPositive();
    assertThat(reduced).isEqualTo(credited);
    assertThat(data.invoices()).hasSize(month.documents().size() - (int) credited);
  }

  // --- the evaluation can fail ---------------------------------------------------------------

  @Test
  @Tag("Q1")
  @Tag("Q2")
  void countsAMethodThatAlwaysSaysTheRightThingAsCorrect() {
    MonthData data =
        MonthData.of(MonthGenerator.generate(3, YearMonth.of(2026, 9), 600, Profile.MESSY));
    Map<Long, Verdict> verdicts = new HashMap<>();
    for (PurchaseLine r : data.records()) {
      var answer = data.answers().get(r.id());
      Verdict verdict = Verdict.nothing();
      if (answer.answer() == RightAnswer.MATCH) {
        long id =
            data.keys().entrySet().stream()
                .filter(e ->
                    e.getValue().supplierTin().equals(answer.supplierTin())
                        && e.getValue().number().equals(answer.invoiceNumber()))
                .findFirst()
                .orElseThrow()
                .getKey();
        verdict = Verdict.matched(id);
      }
      verdicts.put(r.id(), verdict);
    }

    Counts counts = Judge.judge(data, verdicts);

    assertThat(counts.wrong).isZero();
    assertThat(counts.automatic).isPositive();
    assertThat(counts.recall()).isEqualTo(1.0);
    assertThat(withinSmallLimits(counts)).isTrue();
  }

  @Test
  @Tag("Q1")
  void countsEveryAutomaticMatchOfARecordThatHasNoInvoiceAsWrong() {
    MonthData data =
        MonthData.of(MonthGenerator.generate(3, YearMonth.of(2026, 9), 600, Profile.MESSY));
    Map<Long, Verdict> verdicts = new HashMap<>();
    for (PurchaseLine r : data.records()) {
      // Every record gets the first invoice, whatever the answer is
      verdicts.put(r.id(), Verdict.matched(1));
    }

    Counts counts = Judge.judge(data, verdicts);

    assertThat(counts.automatic).isEqualTo(data.records().size());
    assertThat(counts.wrong).isGreaterThan(counts.automatic - 5);
    assertThat(withinSmallLimits(counts)).isFalse();
  }

  @Test
  @Tag("Q2")
  void failsTheSmallLimitsWhenTooFewMatchesAreFound() {
    MonthData data =
        MonthData.of(MonthGenerator.generate(3, YearMonth.of(2026, 9), 600, Profile.MESSY));
    Map<Long, Verdict> verdicts = new HashMap<>();
    data.records().forEach(r -> verdicts.put(r.id(), Verdict.nothing()));

    Counts counts = Judge.judge(data, verdicts);

    assertThat(counts.recall()).isZero();
    assertThat(withinSmallLimits(counts)).isFalse();
  }

  @Test
  @Tag("Q2")
  void countsTheHardCaseApartAndAlsoInASecondRecall() {
    MonthData data =
        MonthData.of(MonthGenerator.generate(3, YearMonth.of(2026, 9), 600, Profile.MESSY));
    Map<Long, Verdict> verdicts = new HashMap<>();
    data.records().forEach(r -> verdicts.put(r.id(), Verdict.nothing()));

    Counts counts = Judge.judge(data, verdicts);

    assertThat(counts.hardRecords).isPositive();
    assertThat(counts.hardOther).isEqualTo(counts.hardRecords);
    assertThat(counts.recallWithHardCase()).isZero();
    assertThat(counts.matchRecords).isGreaterThan(counts.hardRecords);
  }

  // --- the seeds -------------------------------------------------------------------------------

  @Test
  @Tag("Q6")
  void refusesTheFinalSeedsUnlessFinalIsAsked() {
    assertThatThrownBy(() -> Plan.chosen(false, "9001"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> Plan.chosen(false, "8990"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(Plan.chosen(false, null).months().get(0).seed()).isEqualTo(1);
    assertThat(Plan.chosen(false, "5001").usesFinalSeeds()).isFalse();
    Plan finalPlan = Plan.chosen(true, null);
    assertThat(finalPlan.months().get(0).seed()).isEqualTo(9001);
    assertThat(finalPlan.months().get(63).seed()).isEqualTo(9064);
  }

  @Test
  @Tag("Q6")
  void makes64MonthsOf5000RecordsWith16ForEachColumn() {
    Plan plan = Plan.full(1);

    assertThat(plan.months()).hasSize(64);
    assertThat(plan.months()).allMatch(m -> m.records() == 5_000);
    for (Profile profile : Profile.values()) {
      assertThat(plan.months().stream().filter(m -> m.profile() == profile)).hasSize(16);
    }
    assertThat(plan.months().stream().map(Plan.Month::seed).distinct()).hasSize(64);
  }

  @Test
  @Tag("Q6")
  void makes2MonthsOf1000RecordsForEachColumnInTheSmallEvaluation() {
    Plan plan = Plan.small();

    assertThat(plan.months()).hasSize(8);
    assertThat(plan.months()).allMatch(m -> m.records() == 1_000 && m.seed() <= 100);
    for (Profile profile : Profile.values()) {
      assertThat(plan.months().stream().filter(m -> m.profile() == profile)).hasSize(2);
    }
    assertThat(Collections.max(plan.months().stream().map(Plan.Month::seed).toList()))
        .isLessThan(Plan.FINAL_FIRST_SEED);
  }

  @Test
  @Tag("Q6")
  void writesOnlyCountsAndOriginInTheJsonAndMarksOtherRunsAsNotFinal() {
    Evaluation.Result run =
        Evaluation.run(new Plan("one month", List.of(ONE)), Evaluation.allFour());
    var origin = new ReportWriter.Origin("abc", "21", "test computer");

    String md = ReportWriter.markdown(run, origin, false);

    assertThat(md).contains("not the final run").contains("abc").contains("test computer");
    assertThat(md).contains("Q1 wrong matches").contains("Highest real rate");
    assertThat(ReportWriter.json(run, origin)).contains("\"commit\": \"abc\"");
    assertThat(run.all().get("Exact").count(Result.MATCHED))
        .isEqualTo(run.all().get("Exact").automatic);
  }
}
