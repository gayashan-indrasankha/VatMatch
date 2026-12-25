package lk.vatmatch.demo.generator;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Makes a month from a seed, the calendar month, the number of records and a profile, following
 * "Made-up months with known answers" in docs/quality.md. The same input gives the same month.
 *
 * <p>It does not use the matching package. The right answers come from how a record was made, and
 * not from any rule that reads the record.
 */
public final class MonthGenerator {

  /** The made-up company of docs/samples. It is only ever the buyer, never a supplier. */
  public static final String DEFAULT_COMPANY_TIN = "999000001";

  static final int SUPPLIERS = 40;
  private static final int PAIRS_WITH_THE_SAME_NUMBERS = 4;
  private static final double SHARE_AMOUNT = 0.17;
  private static final double OFF_BY_CENTS = 0.20;
  private static final double MISSING_FROM_BOOKS = 0.03;
  private static final BigDecimal VAT_RATE = new BigDecimal("0.18");

  private static final String[] MONTHS = {
    "JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"
  };

  /**
   * Every branch code belongs to one numbering only, so that only a pair of suppliers can collide.
   */
  private static List<String> branchCodes() {
    // A digit in the middle, such as K2A, so that no code can be a word on a demo screen.
    List<String> codes = new ArrayList<>();
    for (char a : "KMNPRSTVXZ".toCharArray()) {
      for (char digit : "23456789".toCharArray()) {
        for (char c : "KMNPRSTVXZ".toCharArray()) {
          codes.add("" + a + digit + c);
        }
      }
    }
    return codes;
  }

  private static final List<String> ADJECTIVES =
      List.of("Amber", "Blue", "Cedar", "Delta", "Ember", "Fern", "Grove", "Harbor");
  private static final List<String> NOUNS =
      List.of("Packaging", "Office Services", "Garment Trims", "Tea Traders", "Printing");
  private static final List<String> UNRELATED_PREFIXES = List.of("INV", "BILL", "REF", "RC");
  private static final List<String> SEPARATORS = List.of("-", " ", "/", "_", ".");

  private final Rng rng;
  private final long seed;
  private final YearMonth month;
  private final int recordCount;
  private final Profile profile;
  private final String companyTin;
  private final String prefix;

  private final List<Supplier> suppliers = new ArrayList<>();
  private final List<Plan> plans = new ArrayList<>();
  private final List<Invoice> extras = new ArrayList<>();
  private double[] supplierWeights;
  private final List<String> freeBranchCodes = new ArrayList<>();

  private MonthGenerator(
      long seed, YearMonth month, int records, Profile profile, String companyTin) {
    if (records < 1) {
      throw new IllegalArgumentException("A month needs at least one record");
    }
    this.seed = seed;
    this.month = month;
    this.recordCount = records;
    this.profile = profile;
    this.companyTin = companyTin;
    this.rng = startFor(seed, month, records, profile);
    this.prefix =
        String.format(
            java.util.Locale.ROOT,
            "%02d%s",
            month.getYear() % 100,
            MONTHS[month.getMonthValue() - 1]);
  }

  /** Where the random numbers of a month start. Every input changes the whole sequence. */
  static Rng startFor(long seed, YearMonth month, int records, Profile profile) {
    return new Rng(
        seed, month.getYear() * 100L + month.getMonthValue(), records, profile.ordinal());
  }

  /** Makes a month for the made-up company of the samples. */
  public static GeneratedMonth generate(long seed, YearMonth month, int records, Profile profile) {
    return generate(seed, month, records, profile, DEFAULT_COMPANY_TIN);
  }

  public static GeneratedMonth generate(
      long seed, YearMonth month, int records, Profile profile, String companyTin) {
    return new MonthGenerator(seed, month, records, profile, companyTin).run();
  }

  // ---------------------------------------------------------------------------------------------

  /** A supplier with its numbering. Two suppliers of a pair share one numbering. */
  private static final class Supplier {
    final int index;
    final String tin;
    final String name;
    final Numbering numbering;
    final List<Invoice> invoices = new ArrayList<>();
    int creditNotes;

    Supplier(int index, String tin, String name, Numbering numbering) {
      this.index = index;
      this.tin = tin;
      this.name = name;
      this.numbering = numbering;
    }
  }

  private record Numbering(List<String> branches, int firstSeq, int stride) {}

  private static final class Invoice {
    Supplier supplier;
    int ordinal;
    String branch;
    int seq;
    String number;
    BigDecimal net;
    BigDecimal vat;
    LocalDate date;

    /** True when the supplier never reported it, so there is no document. */
    boolean phantom;

    BigDecimal creditNet;
    BigDecimal creditVat;
    String creditNumber;
    LocalDate creditDate;
  }

  private static final class Plan {
    final CaseKind kind;
    final Invoice invoice;
    final Supplier recordSupplier;
    final int order;
    Plan partner;

    Plan(CaseKind kind, Invoice invoice, Supplier recordSupplier, int order) {
      this.kind = kind;
      this.invoice = invoice;
      this.recordSupplier = recordSupplier;
      this.order = order;
    }
  }

  // ---------------------------------------------------------------------------------------------

  private GeneratedMonth run() {
    makeSuppliers();
    planRecords();
    planMissingFromBooks();
    giveDates();
    return build();
  }

  private void makeSuppliers() {
    List<String> names = new ArrayList<>();
    for (String adjective : ADJECTIVES) {
      for (String noun : NOUNS) {
        names.add("Demo " + adjective + " " + noun + " (Pvt) Ltd");
      }
    }
    rng.shuffle(names);
    Set<String> tins = new HashSet<>();
    List<String> tinList = new ArrayList<>();
    while (tinList.size() < SUPPLIERS) {
      // The block 9992xxxxx is inside the made-up 999 range of docs/samples, and none of the sample
      // TINs (999000001, 99910000x) is in it.
      String tin = "9992" + String.format(java.util.Locale.ROOT, "%05d", rng.nextInt(100_000));
      if (tins.add(tin)) {
        tinList.add(tin);
      }
    }
    freeBranchCodes.addAll(branchCodes());
    rng.shuffle(freeBranchCodes);
    List<Integer> order = new ArrayList<>();
    for (int i = 0; i < SUPPLIERS; i++) {
      order.add(i);
    }
    rng.shuffle(order);
    Numbering[] numbering = new Numbering[SUPPLIERS];
    // The suppliers at the front of the shuffled order form pairs with identical numbers.
    for (int p = 0; p < PAIRS_WITH_THE_SAME_NUMBERS; p++) {
      Numbering shared = newNumbering();
      numbering[order.get(2 * p)] = shared;
      numbering[order.get(2 * p + 1)] = shared;
    }
    for (int i = 0; i < SUPPLIERS; i++) {
      if (numbering[i] == null) {
        numbering[i] = newNumbering();
      }
      suppliers.add(new Supplier(i, tinList.get(i), names.get(i), numbering[i]));
    }
    supplierWeights = new double[SUPPLIERS];
    double sum = 0;
    for (int i = 0; i < SUPPLIERS; i++) {
      sum += 1 / StrictMath.pow(i + 1, 0.6);
      supplierWeights[i] = sum;
    }
  }

  private Numbering newNumbering() {
    // Branches count up together, so COL and GAL both have an invoice that ends in 00125.
    List<String> mine = new ArrayList<>();
    for (int i = rng.between(1, 3); i > 0; i--) {
      mine.add(freeBranchCodes.remove(freeBranchCodes.size() - 1));
    }
    return new Numbering(List.copyOf(mine), rng.between(100, 900), rng.between(1, 9));
  }

  private Supplier pickSupplier() {
    double x = rng.nextDouble() * supplierWeights[SUPPLIERS - 1];
    int i = 0;
    while (supplierWeights[i] < x) {
      i++;
    }
    return suppliers.get(i);
  }

  private Supplier pickOtherSupplier(Supplier not) {
    Supplier other;
    do {
      other = pickSupplier();
    } while (other == not);
    return other;
  }

  // --- planning --------------------------------------------------------------------------------

  /**
   * The chance that one draw is of this kind, so that records and not draws have the right share.
   */
  private double drawChance(CaseKind kind) {
    double twice = profile.percent(CaseKind.ENTERED_TWICE) / 100;
    double p = profile.percent(kind) / 100;
    // A draw of "entered twice" fills two records, and the other draws fill one.
    return kind == CaseKind.ENTERED_TWICE ? twice / (2 - twice) : 2 * p / (2 - twice);
  }

  private CaseKind drawKind() {
    double x = rng.nextDouble();
    double sum = 0;
    for (CaseKind kind : CaseKind.values()) {
      sum += drawChance(kind);
      if (x < sum) {
        return kind;
      }
    }
    return CaseKind.NOT_REPORTED;
  }

  private void planRecords() {
    while (plans.size() < recordCount) {
      CaseKind kind = drawKind();
      if (kind == CaseKind.ENTERED_TWICE && recordCount - plans.size() < 2) {
        kind = CaseKind.SAME_NUMBER;
      }
      Supplier supplier = pickSupplier();
      switch (kind) {
        case NOT_REPORTED ->
            plans.add(new Plan(kind, newInvoice(supplier, true), supplier, plans.size()));
        case WRONG_SUPPLIER ->
            plans.add(
                new Plan(
                    kind, newInvoice(supplier, false), pickOtherSupplier(supplier), plans.size()));
        case CREDIT_NOTE_NOT_DEDUCTED -> {
          Invoice invoice = newInvoice(supplier, false);
          invoice.creditNet = money(invoice.net.doubleValue() * (0.1 + 0.4 * rng.nextDouble()));
          invoice.creditVat = vatOf(invoice.creditNet);
          invoice.creditNumber =
              prefix
                  + "_"
                  + invoice.branch
                  + "CN_"
                  + String.format(java.util.Locale.ROOT, "%05d", ++supplier.creditNotes);
          plans.add(new Plan(kind, invoice, supplier, plans.size()));
        }
        case ENTERED_TWICE -> {
          Invoice invoice = newInvoice(supplier, false);
          var first = new Plan(kind, invoice, supplier, plans.size());
          var second = new Plan(kind, invoice, supplier, plans.size() + 1);
          first.partner = second;
          second.partner = first;
          plans.add(first);
          plans.add(second);
        }
        default -> plans.add(new Plan(kind, newInvoice(supplier, false), supplier, plans.size()));
      }
    }
  }

  /** Invoices of suppliers that the books never recorded. */
  private void planMissingFromBooks() {
    int real = 0;
    for (Supplier s : suppliers) {
      for (Invoice i : s.invoices) {
        if (!i.phantom) {
          real++;
        }
      }
    }
    // Missing / (missing + recorded) = 3%.
    double each = MISSING_FROM_BOOKS / (1 - MISSING_FROM_BOOKS);
    for (int i = 0; i < real; i++) {
      if (rng.chance(each)) {
        extras.add(newInvoice(pickSupplier(), false));
      }
    }
  }

  private Invoice newInvoice(Supplier supplier, boolean phantom) {
    var invoice = new Invoice();
    invoice.supplier = supplier;
    invoice.phantom = phantom;
    invoice.ordinal = supplier.invoices.size();
    Numbering n = supplier.numbering;
    invoice.branch = n.branches().get(invoice.ordinal % n.branches().size());
    invoice.seq = n.firstSeq() + invoice.ordinal / n.branches().size() * n.stride();
    invoice.number =
        prefix
            + "_"
            + invoice.branch
            + "_"
            + String.format(java.util.Locale.ROOT, "%05d", invoice.seq);
    if (!supplier.invoices.isEmpty() && rng.chance(SHARE_AMOUNT)) {
      invoice.net = rng.pick(supplier.invoices).net;
    } else {
      invoice.net = freshNet();
    }
    invoice.vat = vatOf(invoice.net);
    supplier.invoices.add(invoice);
    return invoice;
  }

  private BigDecimal freshNet() {
    double x = StrictMath.exp(StrictMath.log(2_000) + rng.nextDouble() * StrictMath.log(100));
    // Most amounts are round, as on a real invoice, and the rest have cents.
    long cents = rng.chance(0.6) ? Math.round(x / 50) * 5_000 : Math.round(x * 100);
    return BigDecimal.valueOf(Math.max(cents, 100_000), 2);
  }

  private static BigDecimal vatOf(BigDecimal net) {
    return net.multiply(VAT_RATE).setScale(2, RoundingMode.HALF_UP);
  }

  private static BigDecimal money(double value) {
    return BigDecimal.valueOf(Math.round(value * 100), 2);
  }

  // --- dates -----------------------------------------------------------------------------------

  /** Invoice numbers rise with the date within a supplier, as they do in real books. */
  private void giveDates() {
    int days = month.lengthOfMonth();
    for (Supplier s : suppliers) {
      int[] drawn = new int[s.invoices.size()];
      for (int i = 0; i < drawn.length; i++) {
        drawn[i] = rng.between(1, days);
      }
      java.util.Arrays.sort(drawn);
      for (int i = 0; i < drawn.length; i++) {
        s.invoices.get(i).date = month.atDay(drawn[i]);
      }
    }
    for (Supplier s : suppliers) {
      for (Invoice i : s.invoices) {
        if (i.creditNumber != null) {
          i.creditDate = clamp(i.date.plusDays(rng.between(1, 10)));
        }
      }
    }
  }

  private LocalDate clamp(LocalDate date) {
    return date.isAfter(month.atEndOfMonth()) ? month.atEndOfMonth() : date;
  }

  // --- the files -------------------------------------------------------------------------------

  private GeneratedMonth build() {
    List<Plan> sorted = new ArrayList<>(plans);
    // A duplicate keeps its invoice date or a few days more, so the order is fixed before refs.
    java.util.Map<Plan, LocalDate> dates = new java.util.IdentityHashMap<>();
    for (Plan p : plans) {
      boolean second = p.partner != null && p.partner.order < p.order;
      dates.put(p, second ? clamp(p.invoice.date.plusDays(rng.between(0, 5))) : p.invoice.date);
    }
    sorted.sort(Comparator.<Plan, LocalDate>comparing(dates::get).thenComparingInt(p -> p.order));

    java.util.Map<Plan, String> refs = new java.util.IdentityHashMap<>();
    for (int i = 0; i < sorted.size(); i++) {
      refs.put(
          sorted.get(i),
          String.format(
              java.util.Locale.ROOT,
              "PV-%02d%02d-%05d",
              month.getYear() % 100,
              month.getMonthValue(),
              i + 1));
    }
    List<GeneratedRecord> records = new ArrayList<>();
    List<RecordAnswer> answers = new ArrayList<>();
    for (Plan p : sorted) {
      records.add(record(p, refs.get(p), dates.get(p)));
      Invoice inv = p.invoice;
      boolean noInvoice = p.kind == CaseKind.NOT_REPORTED;
      answers.add(
          new RecordAnswer(
              refs.get(p),
              p.kind,
              p.kind.answer(),
              noInvoice ? null : inv.supplier.tin,
              noInvoice ? null : inv.number,
              p.partner == null ? null : refs.get(p.partner)));
    }

    List<GeneratedDocument> documents = new ArrayList<>();
    List<InvoiceKey> missing = new ArrayList<>();
    for (Supplier s : suppliers) {
      for (Invoice i : s.invoices) {
        if (i.phantom) {
          continue;
        }
        documents.add(document(i, false));
        if (i.creditNumber != null) {
          documents.add(document(i, true));
        }
      }
    }
    for (Invoice i : extras) {
      missing.add(new InvoiceKey(i.supplier.tin, i.number));
    }
    documents.sort(Comparator.comparing(GeneratedDocument::fileName));
    missing.sort(Comparator.comparing(InvoiceKey::supplierTin).thenComparing(InvoiceKey::number));

    List<GeneratedSupplier> list = new ArrayList<>();
    for (Supplier s : suppliers) {
      list.add(new GeneratedSupplier(s.tin, s.name));
    }
    return new GeneratedMonth(
        seed,
        month,
        profile,
        companyTin,
        List.copyOf(list),
        List.copyOf(records),
        List.copyOf(documents),
        List.copyOf(answers),
        List.copyOf(missing));
  }

  private GeneratedDocument document(Invoice i, boolean credit) {
    String number = credit ? i.creditNumber : i.number;
    return new GeneratedDocument(
        i.supplier.tin + "_" + number + ".xml",
        credit,
        i.supplier.tin,
        i.supplier.name,
        number,
        credit ? i.creditDate : i.date,
        credit ? i.creditNet : i.net,
        credit ? i.creditVat : i.vat,
        credit ? i.number : null);
  }

  private GeneratedRecord record(Plan p, String ref, LocalDate date) {
    Invoice inv = p.invoice;
    BigDecimal net = inv.net;
    BigDecimal vat = inv.vat;
    String number =
        switch (p.kind) {
          case WRITTEN_DIFFERENTLY -> writtenDifferently(inv);
          case SHORTENED -> shortened(inv);
          case ONE_SLIP -> slipped(inv, 1);
          case TWO_SLIPS_OR_UNRELATED -> rng.chance(0.5) ? slipped(inv, 2) : unrelated();
          case ENTERED_TWICE ->
              p.partner.order < p.order && rng.chance(0.5) ? writtenDifferently(inv) : inv.number;
          case WRONG_AMOUNT -> rng.chance(0.5) ? writtenDifferently(inv) : inv.number;
          default -> inv.number;
        };
    if (p.kind == CaseKind.WRONG_AMOUNT) {
      int which = rng.nextInt(3);
      if (which != 1) {
        net = wrong(net);
      }
      if (which != 0) {
        vat = wrong(vat);
      }
    } else if (rng.chance(OFF_BY_CENTS)) {
      int which = rng.nextInt(3);
      if (which != 1) {
        net = net.add(cents());
      }
      if (which != 0) {
        vat = vat.add(cents());
      }
    }
    Supplier s = p.recordSupplier;
    return new GeneratedRecord(ref, s.tin, s.name, number, date, net, vat);
  }

  /** Between 1 and 60 cents, up or down. */
  private BigDecimal cents() {
    return BigDecimal.valueOf((rng.chance(0.5) ? 1 : -1) * rng.between(1, 60), 2);
  }

  /** At least Rs 5.00 away, so it never agrees within Rs 1.00 by accident. */
  private BigDecimal wrong(BigDecimal amount) {
    BigDecimal change =
        money(Math.max(5.0, amount.doubleValue() * (0.02 + 0.28 * rng.nextDouble())));
    return rng.chance(0.5) ? amount.add(change) : amount.subtract(change);
  }

  // --- invoice numbers as people write them ----------------------------------------------------

  private List<String> parts(Invoice inv) {
    return List.of(
        prefix.substring(0, 2),
        prefix.substring(2),
        inv.branch,
        String.format(java.util.Locale.ROOT, "%05d", inv.seq));
  }

  /** Other capitals, other separators, other zeros. The groups stay the same. */
  private String writtenDifferently(Invoice inv) {
    List<String> parts = parts(inv);
    for (int attempt = 0; attempt < 50; attempt++) {
      String sep = rng.pick(SEPARATORS);
      String first = rng.chance(0.5) ? "" : sep;
      String digits =
          switch (rng.nextInt(3)) {
            case 0 -> parts.get(3);
            case 1 -> String.valueOf(inv.seq);
            default -> "0" + parts.get(3);
          };
      String text = parts.get(0) + first + parts.get(1) + sep + parts.get(2) + sep + digits;
      text = rng.chance(0.5) ? text.toLowerCase(java.util.Locale.ROOT) : text;
      if (!text.equals(inv.number)) {
        return text;
      }
    }
    return inv.number.toLowerCase(java.util.Locale.ROOT);
  }

  /** Leaves out some of the first groups. The last group stays. */
  private String shortened(Invoice inv) {
    List<String> parts = parts(inv);
    int keep = rng.nextInt(7);
    String sep = rng.pick(SEPARATORS);
    var text = new StringBuilder();
    for (int i = 0; i < 3; i++) {
      if ((keep & (1 << i)) != 0) {
        text.append(parts.get(i)).append(sep);
      }
    }
    text.append(rng.chance(0.5) ? parts.get(3) : String.valueOf(inv.seq));
    return rng.chance(0.3) ? text.toString().toLowerCase(java.util.Locale.ROOT) : text.toString();
  }

  /** One or two slips in the digits of the last group, never a number the supplier really used. */
  private String slipped(Invoice inv, int slips) {
    Set<String> used = new HashSet<>();
    for (Invoice other : inv.supplier.invoices) {
      used.add(other.branch + "|" + other.seq);
    }
    String original = String.valueOf(inv.seq);
    for (int attempt = 0; attempt < 500; attempt++) {
      String d = original;
      for (int s = 0; s < slips; s++) {
        d = slipOnce(d);
      }
      int distance = distance(original, d);
      boolean right = slips == 1 ? distance == 1 : distance >= 2;
      if (right && !used.contains(inv.branch + "|" + d)) {
        return prefix
            + "_"
            + inv.branch
            + "_"
            + String.format(java.util.Locale.ROOT, "%05d", Integer.parseInt(d));
      }
    }
    throw new IllegalStateException("No slip found for " + inv.number);
  }

  private String unrelated() {
    // Six digits are more than any invoice sequence, so the last group never equals one.
    return rng.pick(UNRELATED_PREFIXES) + " " + rng.between(100_000, 999_999);
  }

  /** A changed, missing or extra digit, or two neighbours swapped. Never a leading zero. */
  private String slipOnce(String d) {
    for (int attempt = 0; attempt < 100; attempt++) {
      int at = rng.nextInt(d.length());
      char digit = (char) ('0' + (at == 0 ? rng.between(1, 9) : rng.between(0, 9)));
      String result =
          switch (rng.nextInt(4)) {
            case 0 -> d.substring(0, at) + digit + d.substring(at + 1);
            case 1 -> d.length() < 3 ? d : d.substring(0, at) + d.substring(at + 1);
            case 2 -> d.length() >= 5 ? d : d.substring(0, at) + digit + d.substring(at);
            default ->
                at + 1 < d.length()
                    ? d.substring(0, at) + d.charAt(at + 1) + d.charAt(at) + d.substring(at + 2)
                    : d;
          };
      if (!result.equals(d) && result.charAt(0) != '0') {
        return result;
      }
    }
    return d;
  }

  /**
   * Optimal string alignment distance: a slip is one change, one gap, or one swap of neighbours.
   */
  static int distance(String a, String b) {
    int[][] d = new int[a.length() + 1][b.length() + 1];
    for (int i = 0; i <= a.length(); i++) {
      d[i][0] = i;
    }
    for (int j = 0; j <= b.length(); j++) {
      d[0][j] = j;
    }
    for (int i = 1; i <= a.length(); i++) {
      for (int j = 1; j <= b.length(); j++) {
        int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
        d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost);
        if (i > 1
            && j > 1
            && a.charAt(i - 1) == b.charAt(j - 2)
            && a.charAt(i - 2) == b.charAt(j - 1)) {
          d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
        }
      }
    }
    return d[a.length()][b.length()];
  }
}
