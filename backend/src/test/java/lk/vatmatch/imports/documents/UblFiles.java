package lk.vatmatch.imports.documents;

import com.helger.ubl21.UBL21Marshaller;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import org.xml.sax.SAXException;

/** Made-up UBL documents for tests, and the official UBL 2.1 schema from ph-ubl21. */
final class UblFiles {

  static final String COMPANY_TIN = "999000001";
  static final Path SAMPLES = Path.of("..", "docs", "samples");

  private static final String HEAD =
      "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<%s xmlns=\"urn:oasis:names:specification:ubl:schema:xsd:%s-2\""
          + " xmlns:cac=\"urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2\""
          + " xmlns:cbc=\"urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2\">\n";

  private UblFiles() {}

  /** A good invoice. Tests change it with {@code String.replace} to break one rule. */
  static String invoice(String number) {
    return document("Invoice", number, "") + "</Invoice>";
  }

  static String creditNote(String number, String invoiceNumber) {
    return document(
            "CreditNote",
            number,
            "<cac:BillingReference><cac:InvoiceDocumentReference><cbc:ID>"
                + invoiceNumber
                + "</cbc:ID></cac:InvoiceDocumentReference></cac:BillingReference>\n")
        + "</CreditNote>";
  }

  private static String document(String root, String number, String reference) {
    return HEAD.formatted(root, root)
        + "<cbc:UBLVersionID>2.1</cbc:UBLVersionID>\n"
        + "<cbc:ID>"
        + number
        + "</cbc:ID>\n"
        + "<cbc:IssueDate>2026-10-12</cbc:IssueDate>\n"
        + "<cbc:DocumentCurrencyCode>LKR</cbc:DocumentCurrencyCode>\n"
        + reference
        + party(
            "AccountingSupplierParty",
            "<cac:PartyName><cbc:Name>Sample Ltd</cbc:Name></cac:PartyName>\n",
            "999100001")
        + party("AccountingCustomerParty", "", COMPANY_TIN)
        + "<cac:TaxTotal><cbc:TaxAmount currencyID=\"LKR\">1800.00</cbc:TaxAmount></cac:TaxTotal>\n"
        + "<cac:LegalMonetaryTotal>"
        + "<cbc:LineExtensionAmount currencyID=\"LKR\">10000.00</cbc:LineExtensionAmount>"
        + "<cbc:TaxExclusiveAmount currencyID=\"LKR\">10000.00</cbc:TaxExclusiveAmount>"
        + "<cbc:TaxInclusiveAmount currencyID=\"LKR\">11800.00</cbc:TaxInclusiveAmount>"
        + "<cbc:PayableAmount currencyID=\"LKR\">11800.00</cbc:PayableAmount>"
        + "</cac:LegalMonetaryTotal>\n"
        + line(root);
  }

  private static String party(String element, String name, String tin) {
    return "<cac:"
        + element
        + "><cac:Party>"
        + name
        + "<cac:PartyTaxScheme><cbc:CompanyID>"
        + tin
        + "</cbc:CompanyID><cac:TaxScheme><cbc:ID>VAT</cbc:ID></cac:TaxScheme></cac:PartyTaxScheme>"
        + "</cac:Party></cac:"
        + element
        + ">\n";
  }

  private static String line(String root) {
    String line = root.equals("Invoice") ? "InvoiceLine" : "CreditNoteLine";
    String quantity = root.equals("Invoice") ? "InvoicedQuantity" : "CreditedQuantity";
    return "<cac:"
        + line
        + "><cbc:ID>1</cbc:ID><cbc:"
        + quantity
        + ">1</cbc:"
        + quantity
        + ">"
        + "<cbc:LineExtensionAmount currencyID=\"LKR\">10000.00</cbc:LineExtensionAmount>"
        + "<cac:Item><cbc:Name>Paper</cbc:Name></cac:Item></cac:"
        + line
        + ">\n";
  }

  static byte[] utf8(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  static byte[] sample(String name) {
    try {
      return Files.readAllBytes(SAMPLES.resolve(name));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Throws when the file is not valid UBL 2.1 of the kind named by its root element. */
  static void assertOfficialUbl(byte[] xml, boolean creditNote) throws SAXException, IOException {
    // ph-ubl21 adds the parts of the schema that the UBL files only name, such as CCTS.
    Schema schema =
        creditNote
            ? UBL21Marshaller.creditNote().getSchema()
            : UBL21Marshaller.invoice().getSchema();
    schema.newValidator().validate(new StreamSource(new ByteArrayInputStream(xml)));
  }
}
