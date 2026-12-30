package lk.vatmatch.matching;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import lk.vatmatch.matching.InvoiceIndex.Known;

/**
 * The invoices under one lookup key, in order. It keeps one bit for each of them to say which are
 * used and which a result has named. What it needs for amounts and short forms is made when a
 * record first asks.
 */
final class Shelf {

  /** Up to this many invoices, the amounts are simply checked one by one. */
  private static final int FEW = 64;

  private final List<Known> invoices = new ArrayList<>();
  private long[] used = new long[0];
  private long[] named = new long[0];
  private AmountOrder byNet;
  private AmountOrder byVat;
  private ShortForms shortForms;

  /** Adds the next invoice in order and returns its place. All are added before any lookup. */
  int add(Known invoice) {
    invoices.add(invoice);
    int place = invoices.size() - 1;
    if (place / 64 == used.length) {
      used = Arrays.copyOf(used, used.length * 2 + 1);
      named = Arrays.copyOf(named, named.length * 2 + 1);
    }
    return place;
  }

  Known invoice(int place) {
    return invoices.get(place);
  }

  private int words() {
    return (invoices.size() + 63) / 64;
  }

  Selection nothing() {
    return new Selection(this, new long[words()]);
  }

  Selection all() {
    return new Selection(this, allBits());
  }

  private long[] allBits() {
    long[] bits = new long[words()];
    Arrays.fill(bits, -1L);
    if (invoices.size() % 64 != 0) {
      bits[bits.length - 1] = (1L << (invoices.size() % 64)) - 1;
    }
    return bits;
  }

  Selection of(InvoiceSet set) {
    return of(List.of(set));
  }

  /** The invoices that are in one of these sets. */
  Selection of(List<InvoiceSet> sets) {
    long[] all = allBits();
    long[] bits = new long[words()];
    for (InvoiceSet set : sets) {
      set.addCommon(all, bits);
    }
    return new Selection(this, bits);
  }

  /** The invoices whose amounts agree with these, whatever their numbers. */
  Selection agreeing(BigDecimal net, BigDecimal vat) {
    long[] bits = new long[words()];
    if (invoices.size() <= FEW) {
      for (int place = 0; place < invoices.size(); place++) {
        if (agrees(place, net, vat)) {
          bits[place >>> 6] |= 1L << place;
        }
      }
    } else {
      if (byNet == null) {
        byNet = new AmountOrder(invoices, InvoiceLine::netLeft);
        byVat = new AmountOrder(invoices, InvoiceLine::vatLeft);
      }
      // Net and VAT are judged on their own, so the answer is what both orders have.
      long[] nearNet = byNet.near(net);
      long[] nearVat = byVat.near(vat);
      for (int word = 0; word < bits.length; word++) {
        bits[word] = nearNet[word] & nearVat[word];
      }
    }
    return new Selection(this, bits);
  }

  private boolean agrees(int place, BigDecimal net, BigDecimal vat) {
    InvoiceLine line = invoices.get(place).line();
    return Amounts.agree(net, vat, line.netLeft(), line.vatLeft());
  }

  /** The invoices that have these groups, in order, before their last group. */
  Selection havingInOrder(List<String> earlier) {
    if (earlier.isEmpty()) {
      return all();
    }
    if (shortForms == null) {
      shortForms = new ShortForms(invoices);
    }
    return new Selection(this, shortForms.having(allBits(), earlier));
  }

  long[] used() {
    return used;
  }

  void markUsed(int place) {
    used[place >>> 6] |= 1L << place;
  }

  void name(long[] bits) {
    for (int word = 0; word < bits.length; word++) {
      named[word] |= bits[word];
    }
  }

  void name(int place) {
    named[place >>> 6] |= 1L << place;
  }

  boolean isNamed(int place) {
    return (named[place >>> 6] & (1L << place)) != 0;
  }

  long placesKept() {
    long places = invoices.size() + used.length + named.length;
    if (byNet != null) {
      places += byNet.placesKept() + byVat.placesKept();
    }
    return shortForms == null ? places : places + shortForms.placesKept();
  }
}
