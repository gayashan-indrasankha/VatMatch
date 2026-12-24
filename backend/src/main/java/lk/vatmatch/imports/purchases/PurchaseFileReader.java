package lk.vatmatch.imports.purchases;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.CharacterCodingException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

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

  private static final Pattern TIN = Pattern.compile("[0-9]{9}");
  private static final Pattern DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
  private static final Pattern AMOUNT = Pattern.compile("[0-9]{1,13}(\\.[0-9]{1,2})?");
  private static final Pattern LETTER_OR_DIGIT = Pattern.compile("[A-Za-z0-9]");

  /** Reads the file, or throws {@link FileRefusedException} when the whole file is refused. */
  public PurchaseFile read(InputStream in) {
    var lines = new LineSource(new StrictUtf8Reader(in));
    return readLines(lines);
  }

  /** Same as {@link #read(InputStream)} for text that is already decoded. */
  PurchaseFile read(String text) {
    return readLines(new LineSource(new StringReader(text)));
  }

  private PurchaseFile readLines(LineSource lines) {
    LineScanner header = lines.nextNonBlank();
    if (header != null && header.unclosed()) {
      throw new FileRefusedException(lines.number(), unclosedMessage(lines.number()));
    }
    if (header == null || header.damaged() || !HEADER.equals(header.cells())) {
      throw new FileRefusedException(
          Math.max(lines.number(), 1),
          "The first line must be exactly: " + String.join(",", HEADER));
    }

    var rows = new ArrayList<PurchaseRow>();
    var problems = new ArrayList<RowProblem>();
    var linesByRef = new HashMap<String, List<Integer>>();
    int rowCount = 0;
    LineScanner line;
    while ((line = lines.nextNonBlank()) != null) {
      int number = lines.number();
      if (++rowCount > MAX_ROWS) {
        throw new FileRefusedException(
            number,
            "The file has more than " + MAX_ROWS + " rows. Line " + number + " is the first over.");
      }
      if (line.unclosed()) {
        throw new FileRefusedException(number, unclosedMessage(number));
      }
      String ref = line.ref();
      if (!ref.isEmpty()) {
        linesByRef.computeIfAbsent(ref, k -> new ArrayList<>()).add(number);
      }
      var errors = new ArrayList<String>();
      if (line.tooLong()) {
        errors.add("This line is longer than " + MAX_LINE_LENGTH + " characters");
      }
      if (line.strayQuote()) {
        errors.add("A quote may only stand around a whole value");
      }
      if (line.controlCharacter()) {
        errors.add("This line has a control character, which is not allowed");
      }
      PurchaseRow row = errors.isEmpty() ? validate(number, line, errors) : null;
      if (row != null) {
        rows.add(row);
      } else {
        problems.add(new RowProblem(number, ref, String.join("; ", errors)));
      }
    }
    return rejectDuplicates(rowCount, rows, problems, linesByRef);
  }

  private static String unclosedMessage(int number) {
    return "A quote on line " + number + " is not closed. Close it on the same line.";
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

  private static PurchaseRow validate(int line, LineScanner scanned, List<String> errors) {
    List<String> cells = scanned.cells();
    if (scanned.cellCount() != HEADER.size()) {
      errors.add(
          "The line has " + scanned.cellCount() + " columns, but " + HEADER.size() + " are needed");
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

  /**
   * Reads the characters of one line through a {@link LineScanner}. Nothing is kept beyond {@link
   * #MAX_LINE_LENGTH} characters of a line, but every character is looked at.
   */
  private static final class LineSource {
    private final Reader reader;
    private int number;
    private int pushedBack = -2;
    private boolean first = true;
    private boolean started;
    private boolean badByteNext;

    LineSource(Reader reader) {
      this.reader = reader;
    }

    int number() {
      return number;
    }

    /** The next line that has more than spaces on it, or null at the end. */
    LineScanner nextNonBlank() {
      LineScanner line;
      while ((line = next()) != null) {
        if (!line.blank()) {
          return line;
        }
      }
      return null;
    }

    private LineScanner next() {
      try {
        if (badByteNext) {
          throw notUtf8(number + 1);
        }
        int c = read();
        if (c == -1) {
          return null;
        }
        number++;
        started = true;
        var scanner = new LineScanner();
        while (c != -1 && c != '\n' && c != '\r') {
          scanner.feed((char) c);
          c = read();
        }
        if (c == '\r') {
          try {
            int following = read();
            if (following != '\n') {
              pushedBack = following;
            }
          } catch (CharacterCodingException e) {
            // The bad byte starts the next line, so that line is the one to name.
            badByteNext = true;
          }
        }
        started = false;
        scanner.finish();
        return scanner;
      } catch (CharacterCodingException e) {
        throw notUtf8(started ? number : number + 1);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }

    private static FileRefusedException notUtf8(int line) {
      return new FileRefusedException(
          line,
          "The file is not UTF-8 text. Save it as UTF-8. The problem is on line " + line + ".");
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

  /**
   * Splits one line into cells, one character at a time. A quote opens a quoted value only at the
   * start of a cell, so a quote in the middle of a value cannot swallow later lines. Only the first
   * {@link #MAX_LINE_LENGTH} characters are kept, and at most {@link #MAX_CELLS} cells, however
   * long the line is.
   */
  private static final class LineScanner {
    private enum State {
      CELL_START,
      UNQUOTED,
      QUOTED,
      QUOTED_QUOTE,
      AFTER_CLOSE,
      GARBAGE
    }

    private static final int MAX_CELLS = 8;

    private final List<String> cells = new ArrayList<>();
    private final StringBuilder cell = new StringBuilder();
    private State state = State.CELL_START;
    private int length;
    private int cellCount;
    private boolean quotedCell;
    private boolean nonSpace;
    private boolean stray;
    private boolean control;
    private boolean unclosed;

    void feed(char c) {
      length++;
      boolean space = c == ' ' || c == '\t';
      if (!space) {
        nonSpace = true;
      }
      if (c < 0x20 && c != '\t') {
        control = true;
      }
      switch (state) {
        case CELL_START -> {
          if (space) {
            return;
          }
          if (c == '"') {
            state = State.QUOTED;
            quotedCell = true;
          } else if (c == ',') {
            endCell();
          } else {
            state = State.UNQUOTED;
            keep(c);
          }
        }
        case UNQUOTED -> {
          if (c == ',') {
            endCell();
          } else {
            if (c == '"') {
              stray = true;
            }
            keep(c);
          }
        }
        case QUOTED -> {
          if (c == '"') {
            state = State.QUOTED_QUOTE;
          } else {
            keep(c);
          }
        }
        case QUOTED_QUOTE -> {
          if (c == '"') {
            keep('"');
            state = State.QUOTED;
          } else if (c == ',') {
            endCell();
          } else if (space) {
            state = State.AFTER_CLOSE;
          } else {
            stray = true;
            state = State.GARBAGE;
          }
        }
        case AFTER_CLOSE -> {
          if (c == ',') {
            endCell();
          } else if (!space) {
            stray = true;
            state = State.GARBAGE;
          }
        }
        case GARBAGE -> {
          if (c == ',') {
            endCell();
          }
        }
      }
    }

    /** Call at the end of the line. */
    void finish() {
      unclosed = state == State.QUOTED;
      endCell();
    }

    private void keep(char c) {
      if (length <= MAX_LINE_LENGTH) {
        cell.append(c);
      }
    }

    private void endCell() {
      int end = cell.length();
      if (!quotedCell) {
        while (end > 0 && (cell.charAt(end - 1) == ' ' || cell.charAt(end - 1) == '\t')) {
          end--;
        }
      }
      if (cells.size() < MAX_CELLS) {
        cells.add(cell.substring(0, end));
      }
      cellCount++;
      cell.setLength(0);
      quotedCell = false;
      state = State.CELL_START;
    }

    List<String> cells() {
      return cells;
    }

    int cellCount() {
      return cellCount;
    }

    /** What the first cell says, which is the record reference of a data line. */
    String ref() {
      return cells.get(0);
    }

    boolean blank() {
      return !nonSpace;
    }

    boolean tooLong() {
      return length > MAX_LINE_LENGTH;
    }

    boolean strayQuote() {
      return stray;
    }

    boolean controlCharacter() {
      return control;
    }

    /** A quote opened a value and the line ended before it was closed. */
    boolean unclosed() {
      return unclosed;
    }

    boolean damaged() {
      return stray || control || tooLong();
    }
  }
}
