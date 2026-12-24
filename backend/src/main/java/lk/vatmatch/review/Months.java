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

  /**
   * A whole number from the request. A missing parameter gets the default, an empty one is refused.
   */
  static int number(String text, int whenMissing) {
    if (text == null) {
      return whenMissing;
    }
    if (!text.matches("\\d{1,9}")) {
      throw bad();
    }
    return Integer.parseInt(text);
  }

  /** The page of a list, counted from 0. */
  static int page(String text) {
    return number(text, 0);
  }

  /** The size of a page, 1 to 200, as docs/api.yaml says. */
  static int size(String text) {
    int size = number(text, 50);
    if (size < 1 || size > 200) {
      throw bad();
    }
    return size;
  }

  /** true or false from the request. A missing parameter is no filter, an empty one is refused. */
  static Boolean flag(String text) {
    if (text == null) {
      return null;
    }
    if (text.equals("true") || text.equals("false")) {
      return Boolean.valueOf(text);
    }
    throw bad();
  }

  static String search(String search) {
    // PostgreSQL text cannot hold a NUL character, so it would end as a 500 and not as a refusal.
    if (search != null && (search.length() > 40 || search.indexOf('\u0000') >= 0)) {
      throw bad();
    }
    return search == null || search.isEmpty() ? null : search;
  }

  static ResponseStatusException bad() {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST);
  }
}
