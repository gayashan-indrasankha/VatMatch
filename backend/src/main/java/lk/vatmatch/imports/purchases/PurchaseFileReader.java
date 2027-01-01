package lk.vatmatch.imports.purchases;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

/**
 * Reads the CSV contract of "Purchase records (R1, R2)" in docs/design.md.
 *
 * <p>The bytes are split into lines first, and each line is decoded and parsed alone. That is why a
 * quote that is not closed can never swallow the lines after it. Sizes are counted while reading.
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

  /** No character takes more than 4 bytes in UTF-8, so a longer line has too many characters. */
  private static final int MAX_LINE_BYTES = 4 * MAX_LINE_LENGTH;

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
    return readLines(new LineSource(in));
  }

  /** Same as {@link #read(InputStream)} for text that is already decoded. */
  PurchaseFile read(String text) {
    return read(new java.io.ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
  }

  private PurchaseFile readLines(LineSource lines) {
    Line header = lines.nextNonBlank();
    if (header != null && header.scan().unclosed()) {
      throw new FileRefusedException(lines.number(), unclosedMessage(lines.number()));
    }
    if (header == null || header.cells() == null || !HEADER.equals(header.cells())) {
      throw new FileRefusedException(
          Math.max(lines.number(), 1),
          "The first line must be exactly: " + String.join(",", HEADER));
    }

    var rows = new ArrayList<PurchaseRow>();
    var problems = new ArrayList<RowProblem>();
    var linesByRef = new HashMap<String, List<Integer>>();
    int rowCount = 0;
    Line line;
    while ((line = lines.nextNonBlank()) != null) {
      int number = lines.number();
      if (++rowCount > MAX_ROWS) {
        throw new FileRefusedException(
            number,
            "The file has more than " + MAX_ROWS + " rows. Line " + number + " is the first over.");
      }
      LineScanner scan = line.scan();
      if (scan.unclosed()) {
        throw new FileRefusedException(number, unclosedMessage(number));
      }
      // One source for the reference: Commons CSV when it read the line, so a good row and the
      // duplicate check always agree. The byte scan is only for rows that CSV did not read.
      String ref = line.cells() != null ? line.cells().get(0) : scan.ref();
      if (!ref.isEmpty()) {
        linesByRef.computeIfAbsent(ref, k -> new ArrayList<>()).add(number);
      }
      var errors = new ArrayList<String>();
      if (line.tooLong()) {
        errors.add("This line is longer than " + MAX_LINE_LENGTH + " characters");
      }
      if (scan.strayQuote()) {
        errors.add("A quote may only stand around a whole value");
      }
      if (scan.controlCharacter()) {
        errors.add("This line has a control character, which is not allowed");
      }
      if (errors.isEmpty() && line.cells() == null) {
        errors.add("The quotes on this line are not correct");
      }
      PurchaseRow row = errors.isEmpty() ? validate(number, line.cells(), errors) : null;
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

  /** Other lines named in one sentence. The rest is counted, so a sentence stays short. */
  private static final int NAMED_LINES = 5;

  private static RowProblem duplicate(int line, String ref, List<Integer> same) {
    var named = new ArrayList<String>();
    for (int i = 0; i < same.size() && named.size() < NAMED_LINES; i++) {
      if (same.get(i) != line) {
        named.add(String.valueOf(same.get(i)));
      }
    }
    int more = same.size() - 1 - named.size();
    String lines =
        String.join(", ", named)
            + (more > 0 ? String.format(Locale.ROOT, " and %,d more", more) : "");
    return new RowProblem(
        line,
        ref,
        "record_ref " + ref + " is also on line " + lines + ", so none of these rows was used");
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

  /** One line: what the byte scan saw, and the cells when Commons CSV could read them. */
  private record Line(LineScanner scan, boolean tooLong, List<String> cells) {}

  /**
   * Splits the bytes into lines at \n, \r and \r\n. At most {@link #MAX_LINE_BYTES} bytes of a line
   * are kept, but every byte is looked at. A kept line is decoded with a UTF-8 decoder that reports
   * bad bytes, so the line of a bad byte is known.
   */
  private static final class LineSource {
    private final InputStream in;
    private final byte[] buffer = new byte[8_192];
    private int position;
    private int limit;
    private int number;

    LineSource(InputStream input) {
      var pushback = new PushbackInputStream(input, 3);
      try {
        // Excel puts the invisible mark (BOM) at the start of a UTF-8 file. It is not data.
        byte[] start = pushback.readNBytes(3);
        if (!Arrays.equals(start, new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF})) {
          pushback.unread(start);
        }
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      this.in = pushback;
    }

    int number() {
      return number;
    }

    /** The next line that has more than spaces on it, or null at the end. */
    Line nextNonBlank() {
      Line line;
      while ((line = next()) != null) {
        if (!line.scan().blank()) {
          return line;
        }
      }
      return null;
    }

    private Line next() {
      try {
        int b = read();
        if (b == -1) {
          return null;
        }
        number++;
        var scanner = new LineScanner();
        var kept = new ByteArrayOutputStream();
        boolean overflow = false;
        Utf8Check beyondKept = null;
        while (b != -1 && b != '\n' && b != '\r') {
          scanner.feed(b);
          if (kept.size() < MAX_LINE_BYTES) {
            kept.write(b);
          } else {
            overflow = true;
            if (beyondKept == null) {
              // The same decoder goes on where the kept bytes end, which may be inside a character.
              beyondKept = new Utf8Check(number);
              beyondKept.accept(kept.toByteArray());
            }
            beyondKept.accept(b);
          }
          b = read();
        }
        if (b == '\r' && peek() == '\n') {
          read();
        }
        if (beyondKept != null) {
          beyondKept.finish();
        }
        scanner.finish();
        return decode(scanner, kept.toByteArray(), overflow);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }

    private Line decode(LineScanner scanner, byte[] bytes, boolean overflow) {
      CharsetDecoder decoder =
          StandardCharsets.UTF_8
              .newDecoder()
              .onMalformedInput(CodingErrorAction.REPORT)
              .onUnmappableCharacter(CodingErrorAction.REPORT);
      var text = CharBuffer.allocate(bytes.length);
      // A line that was cut may end inside a character, which is not an error.
      var result = decoder.decode(ByteBuffer.wrap(bytes), text, !overflow);
      if (result.isError()) {
        throw notUtf8(number);
      }
      text.flip();
      boolean tooLong = overflow || text.length() > MAX_LINE_LENGTH;
      List<String> cells = null;
      if (!tooLong && !scanner.strayQuote() && !scanner.controlCharacter()) {
        cells = cellsOf(text.toString());
      }
      return new Line(scanner, tooLong, cells);
    }

    private static FileRefusedException notUtf8(int line) {
      return new FileRefusedException(
          line,
          "The file is not UTF-8 text. Save it as UTF-8. The problem is on line " + line + ".");
    }

    /**
     * Checks the bytes of a long line that are not kept, in small chunks that are thrown away, so
     * memory stays bounded.
     */
    private static final class Utf8Check {
      private final int line;
      private final CharsetDecoder decoder =
          StandardCharsets.UTF_8
              .newDecoder()
              .onMalformedInput(CodingErrorAction.REPORT)
              .onUnmappableCharacter(CodingErrorAction.REPORT);
      private final ByteBuffer in = ByteBuffer.allocate(1_024);
      private final CharBuffer scratch = CharBuffer.allocate(1_024);

      Utf8Check(int line) {
        this.line = line;
      }

      void accept(byte[] bytes) {
        for (byte b : bytes) {
          accept(b & 0xFF);
        }
      }

      void accept(int b) {
        in.put((byte) b);
        if (!in.hasRemaining()) {
          drain(false);
        }
      }

      void finish() {
        drain(true);
      }

      private void drain(boolean endOfInput) {
        in.flip();
        CoderResult result;
        do {
          scratch.clear();
          result = decoder.decode(in, scratch, endOfInput);
          if (result.isError()) {
            throw notUtf8(line);
          }
        } while (result.isOverflow());
        in.compact();
      }
    }

    /** The cells of one clean line, or null when Commons CSV does not accept it. */
    static List<String> cellsOf(String text) {
      try (CSVParser parser =
          CSVParser.builder().setFormat(FORMAT).setReader(new StringReader(text)).get()) {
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

    private int read() throws IOException {
      if (position == limit) {
        limit = in.read(buffer, 0, buffer.length);
        position = 0;
        if (limit <= 0) {
          limit = position = 0;
          return -1;
        }
      }
      return buffer[position++] & 0xFF;
    }

    private int peek() throws IOException {
      int b = read();
      if (b != -1) {
        position--;
      }
      return b;
    }
  }

  /**
   * Looks at every byte of one line and answers the questions that Commons CSV does not: does a
   * quote that opened a value stay open, does a quote stand inside a value, is there a control
   * character, and what is the first cell. A quote opens a quoted value only at the start of a
   * cell, so a quote in the middle of a value cannot swallow later lines. The bytes of a non-ASCII
   * character are all above 0x7F, so they can never be mistaken for a quote or a comma.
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

    private final ByteArrayOutputStream firstCell = new ByteArrayOutputStream();
    private final ByteArrayOutputStream firstRaw = new ByteArrayOutputStream();
    private final byte[] sequence = new byte[4];
    private int sequenceLength;
    private int expected;
    private State state = State.CELL_START;
    private int cellCount;
    private boolean quotedCell;
    private boolean quotedFirst;
    private boolean nonSpace;
    private boolean stray;
    private boolean control;
    private boolean unclosed;

    /** Takes the next byte. The bytes of one non-ASCII character are put together first. */
    void feed(int b) {
      if (expected > 0) {
        if ((b & 0xC0) == 0x80) {
          sequence[sequenceLength++] = (byte) b;
          if (sequenceLength == expected) {
            byte[] raw = Arrays.copyOf(sequence, sequenceLength);
            sequenceLength = 0;
            expected = 0;
            step(new String(raw, StandardCharsets.UTF_8).codePointAt(0), raw);
          }
          return;
        }
        flushBrokenSequence();
      }
      if (b >= 0xC0) {
        sequence[0] = (byte) b;
        sequenceLength = 1;
        expected = b >= 0xF0 ? 4 : b >= 0xE0 ? 3 : 2;
        return;
      }
      step(b, null);
    }

    /** Bytes that are not UTF-8 are refused elsewhere. Here they are only ordinary characters. */
    private void flushBrokenSequence() {
      for (int i = 0; i < sequenceLength; i++) {
        step(sequence[i] & 0xFF, null);
      }
      sequenceLength = 0;
      expected = 0;
    }

    /** One character. {@code raw} is its bytes when it is not ASCII. */
    private void step(int c, byte[] raw) {
      // Commons CSV skips every Character.isWhitespace character around a value, so this does too.
      boolean space = Character.isWhitespace(c);
      if (c != ' ' && c != '\t') {
        nonSpace = true;
      }
      if (c < 0x20 && c != '\t') {
        control = true;
      }
      switch (state) {
        case CELL_START -> {
          if (space) {
            // skipped
          } else if (c == '"') {
            state = State.QUOTED;
            quotedCell = true;
          } else if (c == ',') {
            endCell();
          } else {
            state = State.UNQUOTED;
            keep(c, raw);
          }
        }
        case UNQUOTED -> {
          if (c == ',') {
            endCell();
          } else {
            if (c == '"') {
              stray = true;
            }
            keep(c, raw);
          }
        }
        case QUOTED -> {
          if (c == '"') {
            state = State.QUOTED_QUOTE;
          } else {
            keep(c, raw);
          }
        }
        case QUOTED_QUOTE -> {
          if (c == '"') {
            keep('"', null);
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
      // The first cell as it stands in the file, quotes and spaces included. A comma that ended
      // the cell has already moved on to the next cell, so it is not recorded.
      if (cellCount == 0 && firstRaw.size() < MAX_LINE_BYTES) {
        if (raw == null) {
          firstRaw.write(c);
        } else {
          firstRaw.write(raw, 0, raw.length);
        }
      }
    }

    /** Call at the end of the line. */
    void finish() {
      flushBrokenSequence();
      unclosed = state == State.QUOTED;
      endCell();
    }

    private void keep(int c, byte[] raw) {
      if (cellCount == 0 && firstCell.size() < MAX_LINE_BYTES) {
        if (raw == null) {
          firstCell.write(c);
        } else {
          firstCell.write(raw, 0, raw.length);
        }
      }
    }

    private void endCell() {
      if (cellCount == 0) {
        quotedFirst = quotedCell;
      }
      cellCount++;
      quotedCell = false;
      state = State.CELL_START;
    }

    /** What the first cell says, which is the record reference of a data line. */
    String ref() {
      // Commons CSV reads the first cell as it stands in the file, so it decides, as for good rows.
      var cells = LineSource.cellsOf(firstRaw.toString(StandardCharsets.UTF_8));
      if (cells != null && cells.size() == 1) {
        return cells.get(0);
      }
      // It cannot read that cell, so use the scanner's text, trimmed in the same two steps.
      String text = firstCell.toString(StandardCharsets.UTF_8);
      return quotedFirst ? text.trim() : text.strip().trim();
    }

    boolean blank() {
      return !nonSpace;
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
  }
}
