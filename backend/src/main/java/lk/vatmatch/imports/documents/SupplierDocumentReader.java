package lk.vatmatch.imports.documents;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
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
    try {
      // At most 20 MB, counted while reading. The whole upload is kept so that the end of a zip
      // can be checked against its central directory.
      byte[] upload = new CountingInputStream(in, MAX_UPLOAD_BYTES).readAllBytes();
      var run = new Run(companyTin);
      if (startsWith(upload, ZIP_START) || startsWith(upload, EMPTY_ZIP_START)) {
        readZip(upload, run);
      } else {
        run.add(uploadName, upload.length > MAX_FILE_BYTES ? Bytes.TOO_BIG : upload);
      }
      return run.finish();
    } catch (UploadTooBig e) {
      throw new FileRefusedException(0, "The upload is larger than 20 MB, so nothing was read.");
    } catch (IOException e) {
      throw new FileRefusedException(0, "The zip file is damaged, so nothing was read.");
    }
  }

  private void readZip(byte[] upload, Run run) throws IOException {
    int declared = declaredEntries(upload);
    if (declared > MAX_FILES) {
      throw new FileRefusedException(
          0, "The zip has more than " + MAX_FILES + " files, so nothing was read.");
    }
    int entries = 0;
    long unzipped = 0;
    // A name with the UTF-8 flag is read as UTF-8 whatever the charset is. A name without it comes
    // from an older tool in some code page, and every byte is a character in ISO 8859-1, so no
    // name can refuse the upload. The name is only displayed.
    try (var zip =
        new ZipInputStream(new ByteArrayInputStream(upload), StandardCharsets.ISO_8859_1)) {
      ZipEntry entry;
      while ((entry = zip.getNextEntry()) != null) {
        if (++entries > MAX_FILES) {
          throw new FileRefusedException(
              0, "The zip has more than " + MAX_FILES + " files, so nothing was read.");
        }
        // A folder can hold data too, and unpacking it costs the same, so it is counted as well.
        Bytes bytes = readEntry(zip, MAX_UNZIPPED_BYTES - unzipped);
        unzipped += bytes.total();
        if (unzipped > MAX_UNZIPPED_BYTES) {
          throw new FileRefusedException(
              0, "The zip is larger than 100 MB after unzipping, so nothing was read.");
        }
        if (!entry.isDirectory()) {
          run.add(readableName(entry.getName()), bytes.tooBig() ? Bytes.TOO_BIG : bytes.content());
        }
      }
    } catch (IllegalArgumentException e) {
      // A name flagged as UTF-8 that is not valid UTF-8 makes ZipInputStream throw this.
      throw new IOException("Damaged zip", e);
    }
    // getNextEntry also returns null when the next bytes are not an entry header, so a cut or
    // spoiled zip would lose the files after that point. The directory at the end counts them.
    if (entries != declared) {
      throw new IOException("The zip lists " + declared + " entries and " + entries + " were read");
    }
  }

  /**
   * The stream reads a name without the UTF-8 flag as Latin-1, one character for each byte. Some
   * tools write UTF-8 without the flag, so when those bytes are valid UTF-8 the name is read as
   * that. A name with the flag is already text, and has a character above 0xFF or bytes that are
   * not valid UTF-8, and stays as it is.
   */
  private static String readableName(String name) {
    for (int i = 0; i < name.length(); i++) {
      if (name.charAt(i) > 0xFF) {
        return name;
      }
    }
    try {
      return StandardCharsets.UTF_8
          .newDecoder()
          .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
          .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
          .decode(java.nio.ByteBuffer.wrap(name.getBytes(StandardCharsets.ISO_8859_1)))
          .toString();
    } catch (java.nio.charset.CharacterCodingException e) {
      return name;
    }
  }

  /** The number of entries that the end of the zip declares. Throws when there is no proper end. */
  private static int declaredEntries(byte[] zip) throws IOException {
    int lowest = Math.max(0, zip.length - 22 - 0xFFFF);
    for (int i = zip.length - 22; i >= lowest; i--) {
      if (zip[i] == 'P' && zip[i + 1] == 'K' && zip[i + 2] == 5 && zip[i + 3] == 6) {
        int comment = (zip[i + 20] & 0xFF) | (zip[i + 21] & 0xFF) << 8;
        if (i + 22 + comment == zip.length) {
          int total = (zip[i + 10] & 0xFF) | (zip[i + 11] & 0xFF) << 8;
          if (total == 0xFFFF) {
            // 0xFFFF means "look in the zip64 record". A small zip can have it too, when its tool
            // always writes that record, so the count is unknown and the zip is not understood.
            throw new FileRefusedException(
                0, "The zip is of a kind that VatMatch does not understand, so nothing was read.");
          }
          return total;
        }
      }
    }
    throw new IOException("The zip has no proper end");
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
      var collapsed = new LinkedHashMap<String, List<String>>();
      for (List<SupplierDocument> same : byKey.values()) {
        SupplierDocument first = same.get(0);
        if (same.stream().allMatch(first::sameContentAs)) {
          kept.add(first);
          collapsed.put(
              first.key(), same.stream().skip(1).map(SupplierDocument::fileName).toList());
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
      return new DocumentUpload(files, List.copyOf(kept), List.copyOf(problems), collapsed);
    }
  }
}
