package lk.vatmatch.demo;

import java.time.YearMonth;
import lk.vatmatch.demo.generator.GeneratedMonth;
import lk.vatmatch.demo.generator.MonthGenerator;
import lk.vatmatch.demo.generator.Profile;

/** The month that every reset loads: September 2026, 2,000 records of the typical kind. */
final class SampleMonth {

  static final YearMonth MONTH = YearMonth.of(2026, 9);
  static final int RECORDS = 2_000;
  // A fixed seed, so every reset gives the same month.
  static final long SEED = 20260925L;

  private SampleMonth() {}

  static GeneratedMonth make(String companyTin) {
    return MonthGenerator.generate(SEED, MONTH, RECORDS, Profile.TYPICAL, companyTin);
  }
}
