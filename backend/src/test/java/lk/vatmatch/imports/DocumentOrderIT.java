package lk.vatmatch.imports;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/** Files in any order give the same results (R3, R5). */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "vatmatch.demo=false")
@Tag("R3")
@Tag("R5")
class DocumentOrderIT extends ImportTestBase {

  private static final String ALL =
      "SELECT p.record_ref || '|' || m.result || '|' || m.reason || '|' || coalesce(m.differs, '-')"
          + " || '|' || coalesce(i.number, '-') || '|' || m.could_be || '|'"
          + " || coalesce(m.net_left::text, '-') || '|' || coalesce(m.vat_left::text, '-') || '|'"
          + " || coalesce((SELECT string_agg(ci.number, ',' ORDER BY ci.number)"
          + "     FROM match_candidate c JOIN supplier_invoice ci ON ci.id = c.invoice_id"
          + "     WHERE c.purchase_id = p.id), '-')"
          + " FROM purchase p JOIN match_result m ON m.purchase_id = p.id"
          + " LEFT JOIN supplier_invoice i ON i.id = m.invoice_id ORDER BY p.record_ref";

  private static Map<String, String> sampleFiles() throws IOException {
    var files = new LinkedHashMap<String, String>();
    try (var zip =
        new ZipInputStream(new ByteArrayInputStream(sampleBytes("supplier-documents.zip")))) {
      while (zip.getNextEntry() != null) {
        // The names in the zip do not matter, so each file gets a fixed name, file-0 to file-13.
        files.put("file-" + files.size(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
      }
    }
    return files;
  }

  private static Map<String, String> inOrder(Map<String, String> files, List<String> names) {
    var ordered = new LinkedHashMap<String, String>();
    names.forEach(n -> ordered.put(n, files.get(n)));
    return ordered;
  }

  private List<String> afterZip(Session preparer, Map<String, String> files) throws Exception {
    emptyTheTables();
    upload(preparer, "2026-10", "purchases.csv", sampleBytes("purchases.csv"), null);
    assertThat(uploadDocuments(preparer, "all.zip", zip(files)).body().path("added").asInt())
        .isEqualTo(14);
    return jdbc.queryForList(ALL, String.class);
  }

  private List<String> afterSeparateUploads(Session preparer, Map<String, String> files)
      throws Exception {
    emptyTheTables();
    upload(preparer, "2026-10", "purchases.csv", sampleBytes("purchases.csv"), null);
    for (var file : files.entrySet()) {
      assertThat(
              uploadDocuments(
                      preparer, file.getKey(), file.getValue().getBytes(StandardCharsets.UTF_8))
                  .body()
                  .path("added")
                  .asInt())
          .isEqualTo(1);
    }
    return jdbc.queryForList(ALL, String.class);
  }

  @Test
  void givesTheSameResultsForAnyOrderOfTheFourteenFilesAsAZipOrAsSeparateUploads()
      throws Exception {
    Session preparer = signInAsPreparer();
    Map<String, String> files = sampleFiles();
    assertThat(files).hasSize(14);
    List<String> names = new ArrayList<>(files.keySet());
    List<String> reversed = new ArrayList<>(names);
    Collections.reverse(reversed);
    List<String> shuffled = new ArrayList<>(names);
    Collections.shuffle(shuffled, new Random(7));
    assertThat(shuffled).isNotEqualTo(names).isNotEqualTo(reversed);

    List<String> expected = afterZip(preparer, inOrder(files, names));
    assertThat(expected).hasSize(12);

    assertThat(afterZip(preparer, inOrder(files, reversed))).isEqualTo(expected);
    assertThat(afterZip(preparer, inOrder(files, shuffled))).isEqualTo(expected);
    assertThat(afterSeparateUploads(preparer, inOrder(files, names))).isEqualTo(expected);
    assertThat(afterSeparateUploads(preparer, inOrder(files, reversed))).isEqualTo(expected);
    assertThat(afterSeparateUploads(preparer, inOrder(files, shuffled))).isEqualTo(expected);
  }
}
