package lk.vatmatch.demo.generator;

import java.math.BigDecimal;

/** Writes the shape of docs/samples/invoice.xml and credit-note.xml: UBL 2.1, one line, in LKR. */
final class UblWriter {

  private static final String[] CITIES = {
    "Colombo", "Gampaha", "Kandy", "Galle", "Jaffna", "Matara"
  };

  private UblWriter() {}

  static String write(GeneratedDocument d, String companyTin) {
    String root = d.creditNote() ? "CreditNote" : "Invoice";
    BigDecimal gross = d.net().add(d.vat());
    String net = d.net().toPlainString();
    var x = new StringBuilder(3_000);
    x.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        .append("<!-- Made-up data for VatMatch. Not a real document, company or TIN. -->\n")
        .append('<')
        .append(root)
        .append(" xmlns=\"urn:oasis:names:specification:ubl:schema:xsd:")
        .append(root)
        .append("-2\"\n")
        .append(
            "    xmlns:cac=\"urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2\"\n")
        .append(
            "    xmlns:cbc=\"urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2\">\n")
        .append("  <cbc:UBLVersionID>2.1</cbc:UBLVersionID>\n")
        .append("  <cbc:ID>")
        .append(escape(d.number()))
        .append("</cbc:ID>\n")
        .append("  <cbc:IssueDate>")
        .append(d.issueDate())
        .append("</cbc:IssueDate>\n")
        .append("  <cbc:Note>")
        .append(d.creditNote() ? "TAX CREDIT NOTE" : "TAX INVOICE")
        .append("</cbc:Note>\n")
        .append("  <cbc:DocumentCurrencyCode>LKR</cbc:DocumentCurrencyCode>\n");
    if (d.creditNote()) {
      x.append("  <cac:BillingReference>\n    <cac:InvoiceDocumentReference><cbc:ID>")
          .append(escape(d.creditedNumber()))
          .append("</cbc:ID></cac:InvoiceDocumentReference>\n  </cac:BillingReference>\n");
    }
    party(
        x,
        "AccountingSupplierParty",
        d.supplierName(),
        d.supplierTin(),
        12 + d.supplierTin().charAt(8) - '0');
    party(x, "AccountingCustomerParty", "Demo Company (Pvt) Ltd", companyTin, 34);
    if (!d.creditNote()) {
      x.append("  <cac:Delivery>\n    <cbc:ActualDeliveryDate>")
          .append(d.issueDate())
          .append("</cbc:ActualDeliveryDate>\n  </cac:Delivery>\n");
    }
    x.append("  <cac:TaxTotal>\n    <cbc:TaxAmount currencyID=\"LKR\">")
        .append(d.vat().toPlainString())
        .append("</cbc:TaxAmount>\n  </cac:TaxTotal>\n")
        .append("  <cac:LegalMonetaryTotal>\n")
        .append(amount("LineExtensionAmount", net))
        .append(amount("TaxExclusiveAmount", net))
        .append(amount("TaxInclusiveAmount", gross.toPlainString()))
        .append(amount("PayableAmount", gross.toPlainString()))
        .append("  </cac:LegalMonetaryTotal>\n");
    String line = d.creditNote() ? "CreditNoteLine" : "InvoiceLine";
    String quantity = d.creditNote() ? "CreditedQuantity" : "InvoicedQuantity";
    x.append("  <cac:")
        .append(line)
        .append(">\n    <cbc:ID>1</cbc:ID>\n    <cbc:")
        .append(quantity)
        .append(">1</cbc:")
        .append(quantity)
        .append(">\n")
        .append("    <cbc:LineExtensionAmount currencyID=\"LKR\">")
        .append(net)
        .append("</cbc:LineExtensionAmount>\n")
        .append("    <cac:Item><cbc:Name>Goods supplied</cbc:Name></cac:Item>\n")
        .append("    <cac:Price><cbc:PriceAmount currencyID=\"LKR\">")
        .append(net)
        .append("</cbc:PriceAmount></cac:Price>\n")
        .append("  </cac:")
        .append(line)
        .append(">\n</")
        .append(root)
        .append(">\n");
    return x.toString();
  }

  private static String amount(String element, String value) {
    return "    <cbc:" + element + " currencyID=\"LKR\">" + value + "</cbc:" + element + ">\n";
  }

  private static void party(
      StringBuilder x, String element, String name, String tin, int houseNumber) {
    String city = CITIES[(tin.charAt(7) - '0') % CITIES.length];
    x.append("  <cac:")
        .append(element)
        .append(">\n    <cac:Party>\n")
        .append("      <cac:PartyName><cbc:Name>")
        .append(escape(name))
        .append("</cbc:Name></cac:PartyName>\n")
        .append("      <cac:PostalAddress>\n")
        .append("        <cbc:StreetName>")
        .append(houseNumber)
        .append(" Example Road</cbc:StreetName>\n")
        .append("        <cbc:CityName>")
        .append(city)
        .append("</cbc:CityName>\n")
        .append(
            "        <cac:Country><cbc:IdentificationCode>LK</cbc:IdentificationCode></cac:Country>\n")
        .append("      </cac:PostalAddress>\n")
        .append("      <cac:PartyTaxScheme>\n        <cbc:CompanyID>")
        .append(tin)
        .append("</cbc:CompanyID>\n")
        .append(
            "        <cac:TaxScheme><cbc:ID>VAT</cbc:ID></cac:TaxScheme>\n      </cac:PartyTaxScheme>\n")
        .append("    </cac:Party>\n  </cac:")
        .append(element)
        .append(">\n");
  }

  private static String escape(String text) {
    return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }
}
