package lk.vatmatch.evaluation;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lk.vatmatch.demo.generator.GeneratedMonth;
import lk.vatmatch.demo.generator.MonthGenerator;
import lk.vatmatch.demo.generator.Profile;

/** Makes the months of a plan and gives all methods the same data. */
final class Evaluation {

  /** What one run found. Counts are for each method name and for each column. */
  record Result(
      Plan plan,
      List<String> methods,
      Map<String, Counts> all,
      Map<Profile, Map<String, Counts>> columns,
      Invariants invariants) {}

  private Evaluation() {}

  static List<MatchingMethod> allFour() {
    return List.of(
        Baselines.exact(), Baselines.normalized(), Baselines.broad(), new VatMatchMethod());
  }

  /** The Always true checks look at the last method, so VatMatch's rules must come last. */
  static Result run(Plan plan, List<MatchingMethod> methods) {
    // The months are made one at a time, so the work uses all processors but the answer does not
    // depend on which month ends first: counts are only added up afterwards, in the order of the
    // plan.
    List<MonthResult> results =
        plan.months().parallelStream().map(month -> runMonth(month, methods)).toList();

    Map<String, Counts> all = new LinkedHashMap<>();
    Map<Profile, Map<String, Counts>> columns = new EnumMap<>(Profile.class);
    for (Profile profile : Profile.values()) {
      columns.put(profile, new LinkedHashMap<>());
    }
    for (MatchingMethod method : methods) {
      all.put(method.name(), new Counts());
      for (Profile profile : Profile.values()) {
        columns.get(profile).put(method.name(), new Counts());
      }
    }
    Invariants invariants = new Invariants();
    for (int i = 0; i < results.size(); i++) {
      Plan.Month month = plan.months().get(i);
      for (MatchingMethod method : methods) {
        Counts counts = results.get(i).counts().get(method.name());
        all.get(method.name()).add(counts);
        columns.get(month.profile()).get(method.name()).add(counts);
      }
      invariants.add(results.get(i).invariants());
    }
    return new Result(
        plan, methods.stream().map(MatchingMethod::name).toList(), all, columns, invariants);
  }

  private record MonthResult(Map<String, Counts> counts, Invariants invariants) {}

  private static MonthResult runMonth(Plan.Month month, List<MatchingMethod> methods) {
    GeneratedMonth generated =
        MonthGenerator.generate(month.seed(), month.month(), month.records(), month.profile());
    MonthData data = MonthData.of(generated);
    Map<String, Counts> counts = new LinkedHashMap<>();
    for (MatchingMethod method : methods) {
      counts.put(method.name(), Judge.judge(data, method.run(data.records(), data.invoices())));
    }
    return new MonthResult(counts, Properties.check(month.seed(), data));
  }

  static List<String> namesOf(List<MatchingMethod> methods) {
    return new ArrayList<>(methods.stream().map(MatchingMethod::name).toList());
  }
}
