package lk.vatmatch.demo.generator;

/** How messy a month is. The rates are the table in docs/quality.md, in percent of the records. */
public enum Profile {
  CLEAN(80, 9, 4, 1, 0.5, 1, 0.5, 0.5, 0.5, 3),
  TYPICAL(58, 16, 10, 3, 1.5, 3, 1, 1, 1, 5.5),
  MESSY(42, 20, 14, 5, 3, 4, 2, 2, 2, 6),
  VERY_MESSY(28, 24, 17, 8, 5, 5, 2, 3, 2, 6);

  private final double[] percent;

  Profile(double... percent) {
    this.percent = percent;
  }

  /** The share of records of this case, in percent. */
  public double percent(CaseKind kind) {
    return percent[kind.ordinal()];
  }
}
