package lk.vatmatch.demo.generator;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * One made-up month: the files an upload takes, and the right answer for every record.
 *
 * @param records in the order of the file, which is the order of their dates
 * @param documents sorted by file name
 * @param answers one for each record, in the same order
 * @param missingFromBooks invoices that no record is about, which the supplier reported alone
 */
public record GeneratedMonth(
    long seed,
    YearMonth month,
    Profile profile,
    String companyTin,
    List<GeneratedSupplier> suppliers,
    List<GeneratedRecord> records,
    List<GeneratedDocument> documents,
    List<RecordAnswer> answers,
    List<InvoiceKey> missingFromBooks) {

  /** A zip holds at most 5,000 files and 20 MB, and the reader refuses more. */
  static final int FILES_PER_ZIP = 4_000;

  static final long BYTES_PER_ZIP = 15L * 1024 * 1024;

  /**
   * The purchase file as UTF-8 text with one header line, no BOM, and a line feed after each line.
   */
  public byte[] purchasesCsv() {
    var text =
        new StringBuilder(
            "record_ref,supplier_tin,supplier_name,invoice_number,invoice_date,net_amount,vat_amount\n");
    for (GeneratedRecord r : records) {
      text.append(cell(r.recordRef()))
          .append(',')
          .append(cell(r.supplierTin()))
          .append(',')
          .append(cell(r.supplierName()))
          .append(',')
          .append(cell(r.invoiceNumber()))
          .append(',')
          .append(r.invoiceDate())
          .append(',')
          .append(r.net().toPlainString())
          .append(',')
          .append(r.vat().toPlainString())
          .append('\n');
    }
    return text.toString().getBytes(StandardCharsets.UTF_8);
  }

  private static String cell(String value) {
    boolean quote = value.contains(",") || value.contains("\"") || value.contains("\n");
    return quote ? '"' + value.replace("\"", "\"\"") + '"' : value;
  }

  /** The UBL 2.1 file of one document, written for this month's company. */
  public byte[] xml(GeneratedDocument document) {
    return UblWriter.write(document, companyTin).getBytes(StandardCharsets.UTF_8);
  }

  /**
   * The documents as zip files that the reader accepts. A big month needs more than one, because a
   * zip may hold 5,000 files at most. Files are stored and not compressed, and every entry has the
   * same fixed time, so the bytes depend on nothing but the month.
   */
  public List<byte[]> documentZips() {
    List<byte[]> zips = new ArrayList<>();
    var out = new ByteArrayOutputStream();
    ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8);
    int files = 0;
    long bytes = 0;
    try {
      for (GeneratedDocument document : documents) {
        byte[] xml = xml(document);
        if (files == FILES_PER_ZIP || (files > 0 && bytes + xml.length > BYTES_PER_ZIP)) {
          zip.close();
          zips.add(out.toByteArray());
          out = new ByteArrayOutputStream();
          zip = new ZipOutputStream(out, StandardCharsets.UTF_8);
          files = 0;
          bytes = 0;
        }
        var entry = new ZipEntry(document.fileName());
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(xml.length);
        entry.setCompressedSize(xml.length);
        var crc = new CRC32();
        crc.update(xml);
        entry.setCrc(crc.getValue());
        // The local time is written as it is, so the time zone of the computer does not matter.
        entry.setTimeLocal(LocalDateTime.of(month.getYear(), month.getMonth(), 1, 0, 0));
        zip.putNextEntry(entry);
        zip.write(xml);
        zip.closeEntry();
        files++;
        bytes += xml.length;
      }
      zip.close();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    if (files > 0 || zips.isEmpty()) {
      zips.add(out.toByteArray());
    }
    return zips;
  }
}
