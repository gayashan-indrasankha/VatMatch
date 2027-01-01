package lk.vatmatch.imports.documents;

import static lk.vatmatch.imports.documents.UblFiles.COMPANY_TIN;
import static lk.vatmatch.imports.documents.UblFiles.utf8;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@Tag("R3")
@Tag("R4")
@Tag("T5")
class SupplierDocumentReaderTest {

  private final SupplierDocumentReader reader = new SupplierDocumentReader();

  private DocumentUpload read(String xml) {
    return reader.read(new ByteArrayInputStream(utf8(xml)), "one.xml", COMPANY_TIN);
  }

  private static String good() {
    return UblFiles.invoice("INV-1");
  }

  private void assertRejected(String xml, String reasonPart) {
    DocumentUpload upload = read(xml);
    assertThat(upload.documents()).isEmpty();
    assertThat(upload.problems())
        .singleElement()
        .satisfies(p -> {
          assertThat(p.fileName()).isEqualTo("one.xml");
          assertThat(p.problem()).contains(reasonPart);
        });
  }

  @Test
  void readsEveryFieldOfAnInvoice() {
    DocumentUpload upload = read(good());

    assertThat(upload.problems()).isEmpty();
    assertThat(upload.documents())
        .singleElement()
        .isEqualTo(
            new SupplierDocument(
                "one.xml",
                DocumentType.INVOICE,
                "INV-1",
                LocalDate.of(2026, 10, 12),
                "999100001",
                "Sample Ltd",
                new BigDecimal("10000.00"),
                new BigDecimal("1800.00"),
                null));
  }

  @Test
  void readsACreditNoteWithTheInvoiceItReduces() {
    DocumentUpload upload = read(UblFiles.creditNote("CN-1", "INV-1"));

    assertThat(upload.documents())
        .singleElement()
        .satisfies(d -> {
          assertThat(d.type()).isEqualTo(DocumentType.CREDIT_NOTE);
          assertThat(d.creditedInvoiceNumber()).isEqualTo("INV-1");
        });
  }

  @Test
  void readsBothSamplesAndTheyAreOfficialUbl() throws Exception {
    byte[] invoice = UblFiles.sample("invoice.xml");
    byte[] creditNote = UblFiles.sample("credit-note.xml");
    UblFiles.assertOfficialUbl(invoice, false);
    UblFiles.assertOfficialUbl(creditNote, true);

    DocumentUpload a = reader.read(new ByteArrayInputStream(invoice), "invoice.xml", COMPANY_TIN);
    DocumentUpload b =
        reader.read(new ByteArrayInputStream(creditNote), "credit-note.xml", COMPANY_TIN);

    assertThat(a.problems()).isEmpty();
    assertThat(a.documents())
        .singleElement()
        .satisfies(d -> {
          assertThat(d.number()).isEqualTo("26OCT_COL_00140");
          assertThat(d.net()).isEqualTo("40000.00");
          assertThat(d.vat()).isEqualTo("7200.00");
          assertThat(d.supplierTin()).isEqualTo("999100001");
        });
    assertThat(b.problems()).isEmpty();
    assertThat(b.documents())
        .singleElement()
        .satisfies(d -> {
          assertThat(d.type()).isEqualTo(DocumentType.CREDIT_NOTE);
          assertThat(d.creditedInvoiceNumber()).isEqualTo("26OCT_COL_00140");
        });
  }

  @Test
  void ourOwnMadeUpFilesAreOfficialUblToo() throws Exception {
    UblFiles.assertOfficialUbl(utf8(good()), false);
    UblFiles.assertOfficialUbl(utf8(UblFiles.creditNote("CN-1", "INV-1")), true);
  }

  @Test
  void rejectsAFileWhoseOutermostElementIsNotInvoiceOrCreditNote() {
    assertRejected(good().replace("Invoice", "Order"), "Invoice or CreditNote");
  }

  @Test
  void rejectsAnInvoiceInTheWrongNamespace() {
    assertRejected(good().replace("xsd:Invoice-2", "xsd:Other-2"), "Invoice or CreditNote");
  }

  @Test
  void rejectsAFieldThatIsMissing() {
    assertRejected(good().replace("<cbc:IssueDate>2026-10-12</cbc:IssueDate>", ""), "IssueDate");
  }

  @Test
  void rejectsAFieldThatAppearsTwice() {
    assertRejected(
        good()
            .replace(
                "<cbc:UBLVersionID>",
                "<cbc:IssueDate>2026-10-13</cbc:IssueDate><cbc:UBLVersionID>"),
        "IssueDate must appear exactly once");
  }

  @Test
  void doesNotTakeTheIdOfALineForTheIdOfTheDocument() {
    String withoutNumber = good().replace("<cbc:ID>INV-1</cbc:ID>", "");

    assertRejected(withoutNumber, "ID must appear exactly once");
  }

  @Test
  void rejectsAnAmountThatAppearsTwice() {
    assertRejected(
        good()
            .replace(
                "<cac:LegalMonetaryTotal>",
                "<cac:TaxTotal><cbc:TaxAmount currencyID=\"LKR\">1.00</cbc:TaxAmount></cac:TaxTotal><cac:LegalMonetaryTotal>"),
        "TaxTotal must appear exactly once");
  }

  @Test
  void rejectsACurrencyThatIsNotLkr() {
    assertRejected(
        good().replace("<cbc:DocumentCurrencyCode>LKR", "<cbc:DocumentCurrencyCode>USD"),
        "DocumentCurrencyCode must be LKR");
  }

  @Test
  void rejectsAnAmountWithoutTheCurrency() {
    assertRejected(
        good().replace("<cbc:TaxAmount currencyID=\"LKR\">", "<cbc:TaxAmount>"),
        "TaxAmount must say currencyID");
  }

  @Test
  void rejectsAnAmountInAnotherCurrency() {
    assertRejected(
        good()
            .replace(
                "<cbc:TaxExclusiveAmount currencyID=\"LKR\">",
                "<cbc:TaxExclusiveAmount currencyID=\"USD\">"),
        "TaxExclusiveAmount must say currencyID");
  }

  @ParameterizedTest
  @ValueSource(strings = {"0.00", "-5.00", "1,000.00", "12.345", "abc", "1e3", "12345678901234.00"})
  void rejectsAnAmountThatBreaksTheAmountRule(String amount) {
    assertRejected(
        good()
            .replace(
                ">1800.00</cbc:TaxAmount>", ">" + amount.replace("\"", "") + "</cbc:TaxAmount>")
            .replace(">11800.00<", ">" + amount + "<"),
        "TaxAmount must");
  }

  @Test
  void rejectsATotalThatIsNotNetPlusVat() {
    assertRejected(
        good().replace(">11800.00</cbc:TaxInclusiveAmount>", ">11800.01</cbc:TaxInclusiveAmount>"),
        "net amount plus the VAT amount");
  }

  @Test
  void acceptsAFileWithoutATotalThatIncludesVat() {
    DocumentUpload upload =
        read(good().replaceAll("<cbc:TaxInclusiveAmount.*?</cbc:TaxInclusiveAmount>", ""));

    assertThat(upload.documents()).hasSize(1);
  }

  @Test
  void rejectsABuyerThatIsNotTheCompany() {
    assertRejected(
        good().replace("<cbc:CompanyID>" + COMPANY_TIN, "<cbc:CompanyID>999000002"),
        "buyer is not this company");
  }

  @Test
  void rejectsASupplierTinThatIsNotNineDigits() {
    assertRejected(good().replace("999100001", "99910000"), "Supplier TIN must be 9 digits");
  }

  @Test
  void rejectsADateThatDoesNotExist() {
    assertRejected(good().replace("2026-10-12", "2026-02-30"), "IssueDate must be a real date");
  }

  @Test
  void rejectsANumberOfOnlySymbolsOrOverFortyCharacters() {
    assertRejected(good().replace("INV-1", "---"), "letter (A to Z) or a digit");
    assertRejected(good().replace("INV-1", "A".repeat(41)), "up to 40 characters");
  }

  @Test
  void rejectsACreditNoteWithoutTheInvoiceItReduces() {
    assertRejected(
        UblFiles.creditNote("CN-1", "INV-1")
            .replaceAll("<cac:BillingReference>.*?</cac:BillingReference>", ""),
        "BillingReference must appear exactly once");
  }

  @Test
  void rejectsBrokenXmlAndKeepsReadingTheOtherFiles() throws Exception {
    var zip = new Zips().add("bad.xml", "<Invoice>").add("good.xml", good()).bytes();

    DocumentUpload upload = reader.read(new ByteArrayInputStream(zip), "docs.zip", COMPANY_TIN);

    assertThat(upload.fileCount()).isEqualTo(2);
    assertThat(upload.documents())
        .extracting(SupplierDocument::fileName)
        .containsExactly("good.xml");
    assertThat(upload.problems())
        .singleElement()
        .satisfies(p -> {
          assertThat(p.fileName()).isEqualTo("bad.xml");
          assertThat(p.problem()).contains("not XML");
        });
  }

  @Test
  void rejectsBothFilesWhenTwoFilesContradictEachOtherInAnyOrder() throws Exception {
    String a = good();
    String b = good().replace(">1800.00<", ">1700.00<").replace(">11800.00<", ">11700.00<");

    for (var zip :
        new byte[][] {
          new Zips().add("a.xml", a).add("b.xml", b).bytes(),
          new Zips().add("b.xml", b).add("a.xml", a).bytes()
        }) {
      DocumentUpload upload = reader.read(new ByteArrayInputStream(zip), "docs.zip", COMPANY_TIN);

      assertThat(upload.documents()).isEmpty();
      assertThat(upload.problems())
          .extracting(DocumentProblem::fileName)
          .containsExactlyInAnyOrder("a.xml", "b.xml");
    }
  }

  @Test
  void keepsOneOfTwoFilesThatSayTheSame() throws Exception {
    var zip = new Zips().add("a.xml", good()).add("copy.xml", good()).bytes();

    DocumentUpload upload = reader.read(new ByteArrayInputStream(zip), "docs.zip", COMPANY_TIN);

    assertThat(upload.documents()).extracting(SupplierDocument::fileName).containsExactly("a.xml");
    assertThat(upload.problems()).isEmpty();
  }

  @Test
  void readsAllFourteenDocumentsOfTheSampleZipAndTheyAreOfficialUbl() throws Exception {
    byte[] zip = UblFiles.sample("supplier-documents.zip");

    DocumentUpload upload =
        reader.read(new ByteArrayInputStream(zip), "supplier-documents.zip", COMPANY_TIN);

    assertThat(upload.problems()).isEmpty();
    assertThat(upload.fileCount()).isEqualTo(14);
    assertThat(upload.documents()).hasSize(14);
    assertThat(upload.documents().stream().filter(d -> d.type() == DocumentType.CREDIT_NOTE))
        .hasSize(1);
    try (var in = new java.util.zip.ZipInputStream(new ByteArrayInputStream(zip))) {
      while (in.getNextEntry() != null) {
        byte[] xml = in.readAllBytes();
        UblFiles.assertOfficialUbl(
            xml, new String(xml, java.nio.charset.StandardCharsets.UTF_8).contains("<CreditNote"));
      }
    }
  }

  @Test
  void showsNoControlCharactersAndAtMostTwoHundredCharactersOfAFileName() {
    var document =
        new SupplierDocument(
            "a\nb\u0000c" + "x".repeat(300),
            DocumentType.INVOICE,
            "INV-1",
            LocalDate.of(2026, 10, 12),
            "999100001",
            "Sample Ltd",
            BigDecimal.ONE,
            BigDecimal.ONE,
            null);

    assertThat(document.fileName()).startsWith("a?b?c").hasSize(200);
  }

  @Test
  void readsAZipWhoseEntryNameIsNotUtf8WithoutRefusingTheWholeUpload() throws Exception {
    // An older Windows tool writes "Fáctura.xml" in code page 437 and does not set the UTF-8 flag.
    var bytes = new java.io.ByteArrayOutputStream();
    try (var zip =
        new java.util.zip.ZipOutputStream(bytes, java.nio.charset.Charset.forName("IBM437"))) {
      zip.putNextEntry(new java.util.zip.ZipEntry("F\u00e1ctura.xml"));
      zip.write(utf8(good()));
      zip.closeEntry();
    }

    DocumentUpload upload =
        reader.read(new ByteArrayInputStream(bytes.toByteArray()), "all.zip", COMPANY_TIN);

    assertThat(upload.problems()).isEmpty();
    assertThat(upload.documents())
        .singleElement()
        .satisfies(d -> assertThat(d.number()).isEqualTo("INV-1"));
  }

  @Test
  void showsAUtf8NameWithoutTheUtf8FlagAsItWasWritten() throws Exception {
    // Some tools write the UTF-8 bytes of a name and do not set the flag. Java reads the bytes of
    // a name as Latin-1 here, so the writer is given the bytes as Latin-1 characters.
    String name =
        new String(
            "F\u00e1ctura.xml".getBytes(java.nio.charset.StandardCharsets.UTF_8),
            java.nio.charset.StandardCharsets.ISO_8859_1);
    var bytes = new java.io.ByteArrayOutputStream();
    try (var zip =
        new java.util.zip.ZipOutputStream(bytes, java.nio.charset.StandardCharsets.ISO_8859_1)) {
      zip.putNextEntry(new java.util.zip.ZipEntry(name));
      zip.write(utf8(good()));
      zip.closeEntry();
    }

    DocumentUpload upload =
        reader.read(new ByteArrayInputStream(bytes.toByteArray()), "all.zip", COMPANY_TIN);

    assertThat(upload.documents())
        .singleElement()
        .satisfies(d -> assertThat(d.fileName()).isEqualTo("F\u00e1ctura.xml"));
  }

  @Test
  void showsAFlaggedUtf8NameAsItWasWritten() throws Exception {
    var bytes = new java.io.ByteArrayOutputStream();
    try (var zip =
        new java.util.zip.ZipOutputStream(bytes, java.nio.charset.StandardCharsets.UTF_8)) {
      zip.putNextEntry(new java.util.zip.ZipEntry("F\u00e1ctura-\u0dc1.xml"));
      zip.write(utf8(good()));
      zip.closeEntry();
    }

    DocumentUpload upload =
        reader.read(new ByteArrayInputStream(bytes.toByteArray()), "all.zip", COMPANY_TIN);

    assertThat(upload.documents())
        .singleElement()
        .satisfies(d -> assertThat(d.fileName()).isEqualTo("F\u00e1ctura-\u0dc1.xml"));
  }
}
