package lk.vatmatch.evaluation;

import java.util.ArrayList;
import java.util.List;

/**
 * An invoice number tidied as in "1. Tidy the numbers" in docs/design.md. It is written again here
 * and does not use the matching package, so that a mistake in one does not hide a mistake in the
 * other.
 */
final class Tidy {

  private Tidy() {}

  /**
   * Groups of capital letters and groups of digits, without zeros at the start of a digit group.
   */
  static List<String> groups(String typed) {
    List<String> groups = new ArrayList<>();
    StringBuilder group = new StringBuilder();
    boolean digits = false;
    for (char c : typed.toCharArray()) {
      boolean isDigit = c >= '0' && c <= '9';
      boolean isLetter = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
      if (!isDigit && !isLetter) {
        close(groups, group, digits);
      } else {
        if (isDigit != digits) {
          close(groups, group, digits);
        }
        digits = isDigit;
        group.append(Character.toUpperCase(c));
      }
    }
    close(groups, group, digits);
    return groups;
  }

  /** The groups written one after the other, which is the text that the similarity looks at. */
  static String text(String typed) {
    return String.join("", groups(typed));
  }

  private static void close(List<String> groups, StringBuilder group, boolean digits) {
    if (group.length() == 0) {
      return;
    }
    String text = group.toString();
    group.setLength(0);
    if (digits) {
      int first = 0;
      while (first < text.length() - 1 && text.charAt(first) == '0') {
        first++;
      }
      text = text.substring(first);
    }
    groups.add(text);
  }

  /** The number of single-character changes, additions and removals between two texts. */
  static int editDistance(String a, String b) {
    int[] before = new int[b.length() + 1];
    int[] now = new int[b.length() + 1];
    for (int j = 0; j <= b.length(); j++) {
      before[j] = j;
    }
    for (int i = 1; i <= a.length(); i++) {
      now[0] = i;
      for (int j = 1; j <= b.length(); j++) {
        int change = before[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1);
        now[j] = Math.min(change, Math.min(before[j] + 1, now[j - 1] + 1));
      }
      int[] swap = before;
      before = now;
      now = swap;
    }
    return before[b.length()];
  }
}
