package lk.vatmatch.review;

import java.time.LocalDate;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** The parts of a request that more than one screen reads, checked in one place. */
final class Months {

  private static final Pattern MONTH = Pattern.compile("20\\d{2}-(0[1-9]|1[0-2])");
  private static final Pattern TIN = Pattern.compile("\\d{9}");

  private Months() {}

  /** "2026-10" becomes the first day of that month, which is how the database keeps it. */
  static LocalDate first(String month) {
    if (month == null || !MONTH.matcher(month).matches()) {
      throw bad();
    }
    return LocalDate.parse(month + "-01");
  }

  static String text(LocalDate firstDay) {
    return firstDay.toString().substring(0, 7);
  }

  static String tin(String tin) {
    if (tin != null && !TIN.matcher(tin).matches()) {
      throw bad();
    }
    return tin;
  }

  static String search(String search) {
    if (search != null && search.length() > 40) {
      throw bad();
    }
    return search == null || search.isEmpty() ? null : search;
  }

  static ResponseStatusException bad() {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST);
  }
}
