package lk.vatmatch.imports.documents;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import lk.vatmatch.imports.purchases.FileRefusedException;
import org.w3c.dom.Document;
import org.xml.sax.SAXException;

/**
 * Reads one XML file or one zip of them, following "Supplier documents (R3, R4, R5)" in
 * docs/design.md and "Reading XML safely" in docs/security.md.
 *
 * <p>Every limit is counted while reading, because a zip file can lie about its own sizes. A name
 * in a zip is only shown. Nothing here touches the file system.
 */
public final class SupplierDocumentReader {

  public static final long MAX_UPLOAD_BYTES = 20L * 1024 * 1024;
  public static final int MAX_FILES = 5_000;
  public static final int MAX_FILE_BYTES = 1024 * 1024;
  public static final long MAX_UNZIPPED_BYTES = 100L * 1024 * 1024;

  private static final byte[] ZIP_START = {'P', 'K', 3, 4};
  private static final byte[] EMPTY_ZIP_START = {'P', 'K', 5, 6};

  /**
   * Reads an upload.
   *
   * @param uploadName what the browser called the file, for showing only
   * @param companyTin the buyer TIN that every document must have
   * @throws FileRefusedException when the whole upload is refused
   */
  public DocumentUpload read(InputStream in, String uploadName, String companyTin) {
    var counted = new CountingInputStream(in, MAX_UPLOAD_BYTES);
    var pushback = new PushbackInputStream(counted, ZIP_START.length);
    try {
      byte[] start = pushback.readNBytes(ZIP_START.length);
      pushback.unread(start);
      var run = new Run(companyTin);
      if (startsWith(start, ZIP_START) || startsWith(start, EMPTY_ZIP_START)) {
        readZip(pushback, run);
      } else {
        run.add(uploadName, readFile(pushback));
        drain(pushback);
      }
      return run.finish();
    } catch (UploadTooBig e) {
      throw new FileRefusedException(0, "The upload is larger than 20 MB, so nothing was read.");
    } catch (IOException e) {
      throw new FileRefusedException(0, "The zip file is damaged, so nothing was read.");
    }
  }

  private void readZip(InputStream in, Run run) throws IOException {
    int entries = 0;
    long unzipped = 0;
    try (var zip = new ZipInputStream(in, StandardCharsets.UTF_8)) {
      ZipEntry entry;
      while ((entry = zip.getNextEntry()) != null) {
        if (++entries > MAX_FILES) {
          throw new FileRefusedException(
              0, "The zip has more than " + MAX_FILES + " files, so nothing was read.");
        }
        if (entry.isDirectory()) {
          continue;
        }
        Bytes bytes = readEntry(zip, MAX_UNZIPPED_BYTES - unzipped);
        unzipped += bytes.total();
        if (unzipped > MAX_UNZIPPED_BYTES) {
          throw new FileRefusedException(
              0, "The zip is larger than 100 MB after unzipping, so nothing was read.");
        }
        run.add(entry.getName(), bytes.tooBig() ? Bytes.TOO_BIG : bytes.content());
      }
      // Closing the zip closes the upload, so what is left is read before that.
      drain(in);
    } catch (IllegalArgumentException e) {
      // A name that is not UTF-8 makes ZipInputStream throw this.
      throw new IOException("Damaged zip", e);
    }
  }

  private byte[] readFile(InputStream in) throws IOException {
    Bytes bytes = readEntry(in, Long.MAX_VALUE);
    return bytes.tooBig() ? Bytes.TOO_BIG : bytes.content();
  }

  /**
   * Keeps at most 1 MB and counts every byte after that, up to {@code allowed} more than the budget
   * so that an endless entry stops.
   */
  private static Bytes readEntry(InputStream in, long allowed) throws IOException {
    var kept = new ByteArrayOutputStream();
    byte[] buffer = new byte[8_192];
    long total = 0;
    int n;
    while ((n = in.read(buffer)) > 0) {
      total += n;
      if (total <= MAX_FILE_BYTES) {
        kept.write(buffer, 0, n);
      }
      if (total > allowed) {
        break;
      }
    }
    return new Bytes(total > MAX_FILE_BYTES ? null : kept.toByteArray(), total);
  }

  /** Reads what is left, so that an upload above 20 MB is noticed also after a small file. */
  private static void drain(InputStream in) throws IOException {
    byte[] buffer = new byte[8_192];
    while (in.read(buffer) > 0) {
      // Only the count of the counting stream matters.
    }
  }

  private static boolean startsWith(byte[] bytes, byte[] start) {
    return bytes.length >= start.length
        && java.util.Arrays.equals(bytes, 0, start.length, start, 0, start.length);
  }

  /** The kept bytes of an entry, or null when it was above 1 MB, and how many bytes it had. */
  private record Bytes(byte[] content, long total) {
    static final byte[] TOO_BIG = new byte[0];

    boolean tooBig() {
      return content == null;
    }
  }

  /** The documents and problems of one upload, and the check between files. */
  private static final class Run {
    private final String companyTin;
    private final List<SupplierDocument> documents = new ArrayList<>();
    private final List<DocumentProblem> problems = new ArrayList<>();
    private int files;

    Run(String companyTin) {
      this.companyTin = companyTin;
    }

    void add(String name, byte[] bytes) {
      files++;
      if (bytes == Bytes.TOO_BIG) {
        problems.add(new DocumentProblem(name, "The file is larger than 1 MB after unzipping"));
        return;
      }
      if (startsWith(bytes, ZIP_START) || startsWith(bytes, EMPTY_ZIP_START)) {
        problems.add(new DocumentProblem(name, "A zip inside a zip is not opened"));
        return;
      }
      Document xml;
      try {
        xml = XmlParsers.parse(bytes);
      } catch (SAXException e) {
        // The parser's message may quote the file, so it is not shown.
        problems.add(new DocumentProblem(name, "The file is not XML, or it is not safe to read"));
        return;
      }
      var reasons = new ArrayList<String>();
      SupplierDocument document =
          DocumentContract.read(xml.getDocumentElement(), name, companyTin, reasons);
      if (document == null) {
        problems.add(new DocumentProblem(name, String.join("; ", reasons)));
      } else {
        documents.add(document);
      }
    }

    /**
     * Two files with the same supplier, type and number must say the same. If they differ, all of
     * them are rejected, so the result does not depend on their order in the zip.
     */
    DocumentUpload finish() {
      Map<String, List<SupplierDocument>> byKey = new LinkedHashMap<>();
      for (SupplierDocument d : documents) {
        byKey.computeIfAbsent(d.key(), k -> new ArrayList<>()).add(d);
      }
      var kept = new ArrayList<SupplierDocument>();
      for (List<SupplierDocument> same : byKey.values()) {
        SupplierDocument first = same.get(0);
        if (same.stream().allMatch(first::sameContentAs)) {
          kept.add(first);
        } else {
          for (SupplierDocument d : same) {
            problems.add(
                new DocumentProblem(
                    d.fileName(),
                    "Another file in this upload has the same supplier, type and number"
                        + " but different contents"));
          }
        }
      }
      return new DocumentUpload(files, List.copyOf(kept), List.copyOf(problems));
    }
  }
}
