package lk.vatmatch.matching;

import java.util.ArrayList;
import java.util.List;
import lk.vatmatch.matching.InvoiceIndex.Known;

/**
 * An answer to a lookup: one bit for each invoice of a shelf. The order of the bits is the order of
 * the invoices, so the first ones are the first by number and then supplier TIN. Counting, naming
 * and narrowing down an answer handle 64 invoices in one step, however many it holds. Every method
 * that narrows an answer gives a new one.
 */
final class Selection {

  private final Shelf shelf;
  private final long[] bits;

  Selection(Shelf shelf, long[] bits) {
    this.shelf = shelf;
    this.bits = bits;
  }

  /** Those of them that are also in the other answer about the same shelf. */
  Selection also(Selection other) {
    return and(other.bits);
  }

  /** Those of them whose amounts agree with these. */
  Selection agreeing(java.math.BigDecimal net, java.math.BigDecimal vat) {
    return isEmpty() ? this : and(shelf.agreeing(net, vat).bits);
  }

  Selection used() {
    return and(shelf.used());
  }

  Selection unused() {
    return andNot(shelf.used());
  }

  Selection without(Selection other) {
    return andNot(other.bits);
  }

  private Selection and(long[] other) {
    long[] result = new long[bits.length];
    for (int word = 0; word < bits.length; word++) {
      result[word] = bits[word] & other[word];
    }
    return new Selection(shelf, result);
  }

  private Selection andNot(long[] other) {
    long[] result = new long[bits.length];
    for (int word = 0; word < bits.length; word++) {
      result[word] = bits[word] & ~other[word];
    }
    return new Selection(shelf, result);
  }

  boolean isEmpty() {
    for (long word : bits) {
      if (word != 0) {
        return false;
      }
    }
    return true;
  }

  int count() {
    int count = 0;
    for (long word : bits) {
      count += Long.bitCount(word);
    }
    return count;
  }

  /** The first invoices of the answer, at most this many, in order. */
  List<Known> first(int most) {
    List<Known> first = new ArrayList<>();
    for (int word = 0; word < bits.length && first.size() < most; word++) {
      for (long rest = bits[word]; rest != 0 && first.size() < most; rest &= rest - 1) {
        first.add(shelf.invoice(word * 64 + Long.numberOfTrailingZeros(rest)));
      }
    }
    return first;
  }

  /** Remembers that a result names every invoice of the answer. */
  void name() {
    shelf.name(bits);
  }
}
