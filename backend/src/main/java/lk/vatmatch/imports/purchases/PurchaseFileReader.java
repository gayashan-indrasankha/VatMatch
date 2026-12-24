package lk.vatmatch.imports.purchases;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

/**
 * Reads the CSV contract of "Purchase records (R1, R2)" in docs/design.md.
 *
 * <p>The file is read one line at a time, and each line is parsed alone. That is why a quote that
 * is not closed can never swallow the lines after it. Sizes are counted while reading.
 */
public final class PurchaseFileReader {

  public static final int MAX_ROWS = 10_000;
  static final int MAX_LINE_LENGTH = 2_000;
  static final List<String> HEADER =
      List.of(
          "record_ref",
          "supplier_tin",
          "supplier_name",
          "invoice_number",
          "invoice_date",
          "net_amount",
          "vat_amount");

  private static final CSVFormat FORMAT =
      CSVFormat.Builder.create()
          .setDelimiter(',')
          .setQuote('"')
          .setIgnoreSurroundingSpaces(true)
          .setTrim(true)
          .get();
  private static final Pattern TIN = Pattern.compile("[0-9]{9}");
  private static final Pattern DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
  private static final Pattern AMOUNT = Pattern.compile("[0-9]{1,13}(\\.[0-9]{1,2})?");
  private static final Pattern LETTER_OR_DIGIT = Pattern.compile("[A-Za-z0-9]");

  /** Reads the file, or throws {@link FileRefusedException} when the whole file is refused. */
  public PurchaseFile read(InputStream in) {
    var decoder =
        StandardCharsets.UTF_8
            .newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT);
    var lines = new LineSource(new InputStreamReader(in, decoder));
    return readLines(lines);
  }

  /** Same as {@link #read(InputStream)} for text that is already decoded. */
  PurchaseFile read(String text) {
    return readLines(new LineSource(new StringReader(text)));
  }

  private PurchaseFile readLines(LineSource lines) {
    String headerLine = lines.nextNonBlank();
    if (headerLine == null || !HEADER.equals(headerOf(headerLine, lines.number()))) {
      throw new FileRefusedException(
          Math.max(lines.number(), 1),
          "The first line must be exactly: " + String.join(",", HEADER));
    }

    var rows = new ArrayList<PurchaseRow>();
    var problems = new ArrayList<RowProblem>();
    var linesByRef = new HashMap<String, List<Integer>>();
    int rowCount = 0;
    String line;
    while ((line = lines.nextNonBlank()) != null) {
      int number = lines.number();
      if (++rowCount > MAX_ROWS) {
        throw new FileRefusedException(
            number,
            "The file has more than " + MAX_ROWS + " rows. Line " + number + " is the first over.");
      }
      if (lines.tooLong()) {
        // Only the row is rejected. No valid row comes near this length.
        problems.add(
            new RowProblem(
                number, "", "This line is longer than " + MAX_LINE_LENGTH + " characters"));
        continue;
      }
      if (quotesAreOdd(line)) {
        throw new FileRefusedException(
            number, "A quote on line " + number + " is not closed. Close it on the same line.");
      }
      List<String> cells = cellsOf(line);
      String ref = cells != null && !cells.isEmpty() ? cells.get(0) : "";
      if (!ref.isEmpty()) {
        linesByRef.computeIfAbsent(ref, k -> new ArrayList<>()).add(number);
      }
      if (cells == null) {
        problems.add(new RowProblem(number, ref, "The quotes on this line are not correct"));
        continue;
      }
      var errors = new ArrayList<String>();
      PurchaseRow row = validate(number, cells, errors);
      if (row != null) {
        rows.add(row);
      } else {
        problems.add(new RowProblem(number, ref, String.join("; ", errors)));
      }
    }
    return rejectDuplicates(rowCount, rows, problems, linesByRef);
  }

  private static PurchaseFile rejectDuplicates(
      int rowCount,
      List<PurchaseRow> rows,
      List<RowProblem> problems,
      Map<String, List<Integer>> linesByRef) {
    var good = new ArrayList<PurchaseRow>();
    var all = new ArrayList<RowProblem>(problems);
    var badLines = new HashMap<Integer, Integer>();
    for (int i = 0; i < all.size(); i++) {
      badLines.put(all.get(i).line(), i);
    }
    for (PurchaseRow row : rows) {
      List<Integer> same = linesByRef.get(row.recordRef());
      if (same.size() == 1) {
        good.add(row);
      } else {
        all.add(duplicate(row.line(), row.recordRef(), same));
      }
    }
    // A bad row that also repeats a reference keeps its own reasons and gains this one.
    for (var entry : badLines.entrySet()) {
      RowProblem p = all.get(entry.getValue());
      List<Integer> same = linesByRef.get(p.recordRef());
      if (!p.recordRef().isEmpty() && same.size() > 1) {
        var d = duplicate(p.line(), p.recordRef(), same);
        all.set(
            entry.getValue(),
            new RowProblem(p.line(), p.recordRef(), p.problem() + "; " + d.problem()));
      }
    }
    all.sort(java.util.Comparator.comparingInt(RowProblem::line));
    return new PurchaseFile(rowCount, List.copyOf(good), List.copyOf(all));
  }

  private static RowProblem duplicate(int line, String ref, List<Integer> same) {
    var others = same.stream().filter(l -> l != line).map(String::valueOf).toList();
    return new RowProblem(
        line,
        ref,
        "record_ref "
            + ref
            + " is also on line "
            + String.join(", ", others)
            + ", so none of these rows was used");
  }

  private static List<String> headerOf(String line, int number) {
    if (quotesAreOdd(line)) {
      throw new FileRefusedException(number, "A quote on line " + number + " is not closed.");
    }
    List<String> cells = cellsOf(line);
    return cells == null ? List.of() : cells;
  }

  private static boolean quotesAreOdd(String line) {
    return line.chars().filter(c -> c == '"').count() % 2 != 0;
  }

  /** The cells of one line, or null when the quotes are wrong although they are paired. */
  private static List<String> cellsOf(String line) {
    try (CSVParser parser =
        CSVParser.builder().setFormat(FORMAT).setReader(new StringReader(line)).get()) {
      List<CSVRecord> records = parser.getRecords();
      if (records.size() != 1) {
        return null;
      }
      var cells = new ArrayList<String>();
      records.get(0).forEach(cells::add);
      return cells;
    } catch (IOException | UncheckedIOException | IllegalArgumentException e) {
      return null;
    }
  }

  private static PurchaseRow validate(int line, List<String> cells, List<String> errors) {
    if (cells.size() != HEADER.size()) {
      errors.add("The line has " + cells.size() + " columns, but " + HEADER.size() + " are needed");
      return null;
    }
    String ref = cells.get(0);
    String tin = cells.get(1);
    String name = cells.get(2);
    String number = cells.get(3);
    if (ref.isEmpty() || ref.length() > 40) {
      errors.add("record_ref must be 1 to 40 characters");
    }
    if (!TIN.matcher(tin).matches()) {
      errors.add("supplier_tin must be 9 digits");
    }
    if (name.isEmpty() || name.length() > 200) {
      errors.add("supplier_name must be 1 to 200 characters");
    }
    if (number.isEmpty() || number.length() > 40 || !LETTER_OR_DIGIT.matcher(number).find()) {
      errors.add(
          "invoice_number must be up to 40 characters and have a letter (A to Z) or a digit");
    }
    LocalDate date = date(cells.get(4));
    if (date == null) {
      errors.add("invoice_date must be a real date like 2026-10-05");
    }
    BigDecimal net = amount(cells.get(5));
    if (net == null) {
      errors.add(amountProblem("net_amount"));
    }
    BigDecimal vat = amount(cells.get(6));
    if (vat == null) {
      errors.add(amountProblem("vat_amount"));
    }
    if (!errors.isEmpty()) {
      return null;
    }
    return new PurchaseRow(line, ref, tin, name, number, date, net, vat);
  }

  private static String amountProblem(String column) {
    return column
        + " must be above zero, with at most 13 digits before the point and 2 after, and no"
        + " thousands separators";
  }

  private static LocalDate date(String text) {
    if (!DATE.matcher(text).matches()) {
      return null;
    }
    try {
      return LocalDate.parse(text);
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  private static BigDecimal amount(String text) {
    if (!AMOUNT.matcher(text).matches()) {
      return null;
    }
    BigDecimal value = new BigDecimal(text);
    return value.signum() > 0 ? value.setScale(2) : null;
  }

  /** Splits text into lines of at most {@link #MAX_LINE_LENGTH} characters, counting as it goes. */
  private static final class LineSource {
    private final Reader reader;
    private int number;
    private int pushedBack = -2;
    private boolean first = true;
    private boolean started;
    private boolean tooLong;

    boolean tooLong() {
      return tooLong;
    }

    LineSource(Reader reader) {
      this.reader = reader;
    }

    int number() {
      return number;
    }

    /** The next line that has something other than spaces on it, or null at the end. */
    String nextNonBlank() {
      String line;
      while ((line = next()) != null) {
        if (tooLong || !line.isBlank()) {
          return line;
        }
      }
      return null;
    }

    private String next() {
      try {
        int c = read();
        if (c == -1) {
          return null;
        }
        number++;
        started = true;
        tooLong = false;
        var sb = new StringBuilder();
        while (c != -1 && c != '\n' && c != '\r') {
          if (sb.length() < MAX_LINE_LENGTH) {
            sb.append((char) c);
          } else {
            tooLong = true; // keep reading to the end of the line, but keep nothing more
          }
          c = read();
        }
        if (c == '\r') {
          int following = read();
          if (following != '\n') {
            pushedBack = following;
          }
        }
        started = false;
        return sb.toString();
      } catch (CharacterCodingException e) {
        int bad = started ? number : number + 1;
        throw new FileRefusedException(
            bad,
            "The file is not UTF-8 text. Save it as UTF-8. The problem is on line " + bad + ".");
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }

    private int read() throws IOException {
      int c;
      if (pushedBack != -2) {
        c = pushedBack;
        pushedBack = -2;
      } else {
        c = reader.read();
      }
      if (first) {
        first = false;
        if (c == '\uFEFF') {
          return read();
        }
      }
      return c;
    }
  }
}
