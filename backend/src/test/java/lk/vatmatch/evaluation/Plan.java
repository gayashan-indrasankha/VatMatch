package lk.vatmatch.evaluation;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import lk.vatmatch.demo.generator.Profile;

/** Which months an evaluation makes. */
record Plan(String name, List<Month> months) {

  /** One month to generate. */
  record Month(long seed, YearMonth month, int records, Profile profile) {}

  /** The seeds of the final numbers, which nobody runs before the review has passed. */
  static final long FINAL_FIRST_SEED = 9001;

  static final long FINAL_LAST_SEED = 9064;

  /** Seeds 1 to 100 are for building and trial runs. */
  static final long BUILDING_LAST_SEED = 100;

  /** The small evaluation of every build: 2 months of 1,000 records for each column. */
  static Plan small() {
    List<Month> months = new ArrayList<>();
    long seed = 1;
    for (Profile profile : Profile.values()) {
      for (int i = 0; i < 2; i++) {
        months.add(new Month(seed, YearMonth.of(2026, (int) seed), 1_000, profile));
        seed++;
      }
    }
    return new Plan("small: 8 months of 1,000 records, seeds 1 to 8", months);
  }

  /**
   * The full evaluation: 64 months of 5,000 records, 16 for each column, on the seeds first to
   * first + 63. The calendar month goes round the year.
   */
  static Plan full(long first) {
    List<Month> months = new ArrayList<>();
    for (int i = 0; i < 64; i++) {
      Profile profile = Profile.values()[i / 16];
      months.add(new Month(first + i, YearMonth.of(2026, i % 12 + 1), 5_000, profile));
    }
    return new Plan(
        "full: 64 months of 5,000 records, seeds " + first + " to " + (first + 63), months);
  }

  /** Only -Dfinal and -Dfinal=true ask for the final run. -Dfinal=false does not. */
  static boolean asksForFinal(String property) {
    return property != null && (property.isEmpty() || property.equals("true"));
  }

  /** True when any month of the plan uses a final seed. */
  boolean usesFinalSeeds() {
    return months.stream()
        .anyMatch(m -> m.seed() >= FINAL_FIRST_SEED && m.seed() <= FINAL_LAST_SEED);
  }

  /**
   * The plan that a run asks for. The final seeds need {@code final}, and then they are the only
   * ones. {@code seeds} gives the first seed of a trial run, which may not touch the final seeds.
   * Seeds 1 to 100 are the default, for building.
   */
  static Plan chosen(boolean finalRun, String seeds) {
    if (finalRun) {
      return full(FINAL_FIRST_SEED);
    }
    long first = seeds == null ? 1 : Long.parseLong(seeds);
    // Checked before the plan is made, because a very large first seed would wrap round to a
    // negative number when 63 is added.
    if (first < 1 || first > BUILDING_LAST_SEED - 63) {
      throw new IllegalArgumentException(
          "A trial run uses seeds 1 to "
              + BUILDING_LAST_SEED
              + ", so the first seed is 1 to "
              + (BUILDING_LAST_SEED - 63)
              + ". Seeds "
              + FINAL_FIRST_SEED
              + " to "
              + FINAL_LAST_SEED
              + " are the final seeds and need -Dfinal.");
    }
    return full(first);
  }
}
