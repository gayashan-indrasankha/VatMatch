package lk.vatmatch.matching;

import java.util.ArrayList;
import java.util.List;

/**
 * An invoice number after "1. Tidy the numbers" in docs/design.md: groups of capital letters and
 * groups of digits, without zeros at the start of a digit group.
 *
 * <p>Only the ASCII letters A to Z and digits 0 to 9 count. Every other character, including
 * letters such as é or Sinhala letters and digits of other scripts, only separates groups. This
 * keeps the result the same on every computer, because no locale is used.
 */
record InvoiceNumber(List<String> groups) {

  /** How a record's number relates to an invoice's number. */
  enum Kind {
    SAME,
    SHORT_FORM,
    MISTYPED,
    DIFFERENT
  }

  InvoiceNumber {
    groups = List.copyOf(groups);
  }

  /** Tidies the number as typed. Text with no letter and no digit gives no groups. */
  static InvoiceNumber tidy(String typed) {
    List<String> groups = new ArrayList<>();
    StringBuilder group = new StringBuilder();
    boolean digits = false;
    for (int i = 0; i < typed.length(); i++) {
      char c = typed.charAt(i);
      boolean isDigit = c >= '0' && c <= '9';
      boolean isLetter = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
      if (!isDigit && !isLetter) {
        close(groups, group, digits);
        continue;
      }
      if (isDigit != digits) {
        close(groups, group, digits);
      }
      digits = isDigit;
      group.append(isLetter && c >= 'a' ? (char) (c - 'a' + 'A') : c);
    }
    close(groups, group, digits);
    return new InvoiceNumber(groups);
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

  /** The last group, which the lookup by supplier and last group uses. Null if there is none. */
  String lastGroup() {
    return groups.isEmpty() ? null : groups.get(groups.size() - 1);
  }

  /**
   * Says how this number, as the purchase record has it, relates to the supplier's invoice number.
   * A number without groups is never the same as anything, because that would match records that
   * have no usable number at all. The work is one pass over the groups, so it grows with the length
   * of the numbers and with nothing else.
   */
  Kind kindAgainst(InvoiceNumber invoice) {
    if (groups.isEmpty() || invoice.groups.isEmpty()) {
      return Kind.DIFFERENT;
    }
    if (groups.equals(invoice.groups)) {
      return Kind.SAME;
    }
    if (isShortFormOf(invoice)) {
      return Kind.SHORT_FORM;
    }
    if (isOneSlipFrom(invoice)) {
      return Kind.MISTYPED;
    }
    return Kind.DIFFERENT;
  }

  /** The record leaves out groups, keeps the others in order, and its last group is equal. */
  boolean isShortFormOf(InvoiceNumber invoice) {
    if (groups.size() >= invoice.groups.size()) {
      return false;
    }
    int mine = groups.size() - 1;
    int theirs = invoice.groups.size() - 1;
    if (!groups.get(mine).equals(invoice.groups.get(theirs))) {
      return false;
    }
    // Walk both from the end. Taking the nearest equal group first never loses a match.
    mine--;
    theirs--;
    while (mine >= 0 && theirs >= 0) {
      if (groups.get(mine).equals(invoice.groups.get(theirs))) {
        mine--;
      }
      theirs--;
    }
    return mine < 0;
  }

  /** Same number of groups, and exactly one group differs, by one slip. */
  boolean isOneSlipFrom(InvoiceNumber invoice) {
    if (groups.size() != invoice.groups.size()) {
      return false;
    }
    boolean slipFound = false;
    for (int i = 0; i < groups.size(); i++) {
      String mine = groups.get(i);
      String theirs = invoice.groups.get(i);
      if (mine.equals(theirs)) {
        continue;
      }
      if (slipFound || !isOneSlip(mine, theirs)) {
        return false;
      }
      slipFound = true;
    }
    return slipFound;
  }

  /** One character changed, missing or extra, or two neighbours swapped. */
  static boolean isOneSlip(String a, String b) {
    int shorter = Math.min(a.length(), b.length());
    if (Math.abs(a.length() - b.length()) > 1) {
      return false;
    }
    int i = 0;
    while (i < shorter && a.charAt(i) == b.charAt(i)) {
      i++;
    }
    if (i == a.length() && i == b.length()) {
      return false; // no slip at all
    }
    if (a.length() == b.length()) {
      boolean changed = a.regionMatches(i + 1, b, i + 1, a.length() - i - 1);
      boolean swapped =
          i + 1 < a.length()
              && a.charAt(i) == b.charAt(i + 1)
              && a.charAt(i + 1) == b.charAt(i)
              && a.regionMatches(i + 2, b, i + 2, a.length() - i - 2);
      return changed || swapped;
    }
    return oneCharacterMore(a, b, i) || oneCharacterMore(b, a, i);
  }

  /** True when longer is other with one extra character, the first difference being at i. */
  private static boolean oneCharacterMore(String longer, String other, int i) {
    return longer.length() == other.length() + 1
        && longer.regionMatches(i + 1, other, i, other.length() - i);
  }
}
