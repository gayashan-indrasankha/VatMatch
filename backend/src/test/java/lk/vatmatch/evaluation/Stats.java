package lk.vatmatch.evaluation;

/** The exact limit for a rate that was seen as k mistakes in n tries. */
final class Stats {

  private Stats() {}

  /**
   * The highest real rate p for which seeing k or fewer mistakes in n tries still has a chance of
   * at least 5%. This is the one-sided exact (Clopper-Pearson) upper limit of 95%. With no mistake
   * it is about 3 divided by n.
   */
  static double upperLimit95(long k, long n) {
    if (n <= 0 || k >= n) {
      return 1;
    }
    double low = (double) k / n;
    double high = 1;
    for (int step = 0; step < 100; step++) {
      double middle = (low + high) / 2;
      // The chance of k or fewer mistakes falls as p rises. We look for the p where it is 5%.
      if (logChanceOfAtMost(k, n, middle) > Math.log(0.05)) {
        low = middle;
      } else {
        high = middle;
      }
    }
    return high;
  }

  /**
   * log of P(X <= k) for X with the binomial distribution, added up in logs so it cannot underflow.
   */
  static double logChanceOfAtMost(long k, long n, double p) {
    if (p <= 0) {
      return 0;
    }
    if (p >= 1) {
      return k >= n ? 0 : Double.NEGATIVE_INFINITY;
    }
    double logP = Math.log(p);
    double logQ = Math.log1p(-p);
    double term = n * logQ;
    double largest = term;
    // Two passes: the largest term first, then the sum around it.
    double[] terms = new double[(int) k + 1];
    terms[0] = term;
    for (int i = 0; i < k; i++) {
      term += Math.log((double) (n - i) / (i + 1)) + logP - logQ;
      terms[i + 1] = term;
      largest = Math.max(largest, term);
    }
    double sum = 0;
    for (double t : terms) {
      sum += Math.exp(t - largest);
    }
    return largest + Math.log(sum);
  }
}
