package lk.vatmatch.imports.documents;

import static lk.vatmatch.imports.documents.UblFiles.COMPANY_TIN;
import static lk.vatmatch.imports.documents.UblFiles.utf8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import lk.vatmatch.imports.purchases.FileRefusedException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** T6 and T7 of docs/security.md, and the table "Refuses the whole upload" in the design. */
@Tag("T6")
@Tag("T7")
class ZipAttackTest {

  private static final int MB = 1024 * 1024;

  private final SupplierDocumentReader reader = new SupplierDocumentReader();

  private DocumentUpload read(byte[] bytes) {
    return reader.read(new ByteArrayInputStream(bytes), "upload.zip", COMPANY_TIN);
  }

  private static String good(int n) {
    return UblFiles.invoice("INV-" + n);
  }

  /** A zip with entries made on the fly, so the test never holds the unpacked size in memory. */
  private static byte[] zipOfZeros(int entries, long bytesEach) throws IOException {
    var out = new ByteArrayOutputStream();
    try (var zip = new ZipOutputStream(out)) {
      byte[] zeros = new byte[MB];
      for (int i = 0; i < entries; i++) {
        zip.putNextEntry(new ZipEntry("zero-" + i + ".xml"));
        for (long written = 0; written < bytesEach; written += zeros.length) {
          zip.write(zeros, 0, (int) Math.min(zeros.length, bytesEach - written));
        }
        zip.closeEntry();
      }
    }
    return out.toByteArray();
  }

  private static void assertRefusedWhole(Runnable read, String sentence) {
    assertThatThrownBy(read::run)
        .isInstanceOf(FileRefusedException.class)
        .hasMessageContaining(sentence);
  }

  @Test
  void refusesASmallZipThatUnpacksToMoreThanOneHundredMegabytes() throws IOException {
    byte[] zip = zipOfZeros(101, MB);

    assertThat(zip.length).isLessThan(MB);
    assertRefusedWhole(() -> read(zip), "larger than 100 MB after unzipping");
  }

  @Test
  void refusesOneEntryOfTwoHundredMegabytesWithoutKeepingItInMemory() throws IOException {
    byte[] zip = zipOfZeros(1, 200L * MB);

    assertRefusedWhole(() -> read(zip), "larger than 100 MB after unzipping");
  }

  @Test
  void readsAZipOfExactlyOneHundredMegabytesAndRejectsEachFileOfItAlone() throws IOException {
    byte[] zip = zipOfZeros(100, MB);

    DocumentUpload upload = read(zip);

    assertThat(upload.fileCount()).isEqualTo(100);
    assertThat(upload.problems()).hasSize(100);
  }

  @Test
  void rejectsOnlyTheEntryAboveOneMegabyteAndReadsTheOthers() throws IOException {
    var out = new ByteArrayOutputStream();
    try (var zip = new ZipOutputStream(out)) {
      zip.putNextEntry(new ZipEntry("big.xml"));
      zip.write(new byte[MB + 1]);
      zip.putNextEntry(new ZipEntry("good.xml"));
      zip.write(utf8(good(1)));
    }

    DocumentUpload upload = read(out.toByteArray());

    assertThat(upload.documents())
        .extracting(SupplierDocument::fileName)
        .containsExactly("good.xml");
    assertThat(upload.problems())
        .singleElement()
        .satisfies(p -> {
          assertThat(p.fileName()).isEqualTo("big.xml");
          assertThat(p.problem()).contains("larger than 1 MB");
        });
  }

  @Test
  void refusesAZipWithMoreThanFiveThousandFiles() throws IOException {
    var zips = new Zips();
    for (int i = 0; i <= SupplierDocumentReader.MAX_FILES; i++) {
      zips.add("f" + i + ".xml", "x");
    }
    byte[] zip = zips.bytes();

    assertRefusedWhole(() -> read(zip), "more than 5000 files");
  }

  @Test
  void readsAZipWithExactlyFiveThousandFiles() {
    var zips = new Zips();
    for (int i = 0; i < SupplierDocumentReader.MAX_FILES; i++) {
      zips.add("f" + i + ".xml", "x");
    }

    DocumentUpload upload = read(zips.bytes());

    assertThat(upload.fileCount()).isEqualTo(5000);
  }

  @Test
  void doesNotOpenAZipInsideAZip() {
    byte[] inner = new Zips().add("inner.xml", good(1)).bytes();
    byte[] outer = new Zips().add("inner.zip", inner).add("good.xml", good(2)).bytes();

    DocumentUpload upload = read(outer);

    assertThat(upload.documents()).extracting(SupplierDocument::number).containsExactly("INV-2");
    assertThat(upload.problems())
        .singleElement()
        .satisfies(p -> {
          assertThat(p.fileName()).isEqualTo("inner.zip");
          assertThat(p.problem()).contains("zip inside a zip");
        });
  }

  @Test
  void treatsFileNamesAsTextAndWritesNothingUnderThem() {
    List<String> names =
        List.of(
            "../vatmatch-t7-marker.xml",
            "/vatmatch-t7-marker.xml",
            "C:\\vatmatch-t7-marker.xml",
            "..\\..\\vatmatch-t7-marker.xml",
            "a/../../vatmatch-t7-marker.xml");
    var zips = new Zips();
    for (int i = 0; i < names.size(); i++) {
      zips.add(names.get(i), good(i));
    }

    DocumentUpload upload = read(zips.bytes());

    assertThat(upload.problems()).isEmpty();
    assertThat(upload.documents())
        .extracting(SupplierDocument::fileName)
        .containsExactlyElementsOf(names);
    for (String where :
        List.of(
            "vatmatch-t7-marker.xml",
            "../vatmatch-t7-marker.xml",
            "/vatmatch-t7-marker.xml",
            "C:/vatmatch-t7-marker.xml")) {
      assertThat(Files.exists(Path.of(where))).as(where).isFalse();
    }
  }

  @Test
  void showsAFileNameWithoutControlCharactersAndNotLongerThanTwoHundred() {
    byte[] zip = new Zips().add("a\nb\u0000c" + "x".repeat(300), "<broken").bytes();

    DocumentUpload upload = read(zip);

    assertThat(upload.problems())
        .singleElement()
        .satisfies(p -> {
          assertThat(p.fileName()).startsWith("a?b?c").hasSize(200);
        });
  }

  @Test
  void refusesAnUploadOfMoreThanTwentyMegabytesAndStopsReadingIt() throws IOException {
    var out = new ByteArrayOutputStream();
    var random = new Random(1);
    byte[] noise = new byte[MB];
    try (var zip = new ZipOutputStream(out)) {
      for (int i = 0; i < 21; i++) {
        random.nextBytes(noise);
        var entry = new ZipEntry("noise-" + i + ".bin");
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(MB);
        var crc = new java.util.zip.CRC32();
        crc.update(noise);
        entry.setCrc(crc.getValue());
        zip.putNextEntry(entry);
        zip.write(noise);
        zip.closeEntry();
      }
    }

    assertRefusedWhole(() -> read(out.toByteArray()), "larger than 20 MB");
  }

  @Test
  void refusesAnXmlFileOfMoreThanTwentyMegabytesToo() {
    var endless =
        new InputStream() {
          private long left = 25L * MB;

          @Override
          public int read() {
            return left-- > 0 ? 'x' : -1;
          }
        };

    assertRefusedWhole(() -> reader.read(endless, "big.xml", COMPANY_TIN), "larger than 20 MB");
  }

  @Test
  void refusesADamagedZip() {
    byte[] zip = new Zips().add("a.xml", good(1)).add("b.xml", good(2)).bytes();
    byte[] truncated = Arrays.copyOf(zip, zip.length / 2);
    byte[] garbage = new byte[200];
    new Random(2).nextBytes(garbage);
    garbage[0] = 'P';
    garbage[1] = 'K';
    garbage[2] = 3;
    garbage[3] = 4;

    assertRefusedWhole(() -> read(truncated), "damaged");
    assertRefusedWhole(() -> read(garbage), "damaged");
  }

  @Test
  void recognisesAZipByItsFirstBytesAndNotByItsName() {
    byte[] zip = new Zips().add("a.xml", good(1)).bytes();

    DocumentUpload zipNamedXml =
        reader.read(new ByteArrayInputStream(zip), "docs.xml", COMPANY_TIN);
    DocumentUpload xmlNamedZip =
        reader.read(new ByteArrayInputStream(utf8(good(2))), "docs.zip", COMPANY_TIN);

    assertThat(zipNamedXml.documents())
        .extracting(SupplierDocument::number)
        .containsExactly("INV-1");
    assertThat(xmlNamedZip.documents())
        .extracting(SupplierDocument::number)
        .containsExactly("INV-2");
  }

  @Test
  void readsAnEmptyZipAsNoFilesAndAnEmptyUploadAsOneBadFile() throws IOException {
    var out = new ByteArrayOutputStream();
    new ZipOutputStream(out).close();

    assertThat(read(out.toByteArray()).fileCount()).isZero();
    DocumentUpload empty =
        reader.read(new ByteArrayInputStream(new byte[0]), "empty.xml", COMPANY_TIN);
    assertThat(empty.problems()).hasSize(1);
  }

  @Test
  void skipsDirectoryEntries() {
    byte[] zip = new Zips().add("folder/", new byte[0]).add("folder/a.xml", good(1)).bytes();

    DocumentUpload upload = read(zip);

    assertThat(upload.fileCount()).isEqualTo(1);
    assertThat(upload.documents()).hasSize(1);
  }
}
