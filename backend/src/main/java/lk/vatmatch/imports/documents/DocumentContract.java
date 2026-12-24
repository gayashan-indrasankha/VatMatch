package lk.vatmatch.imports.documents;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * The contract of "Supplier documents (R3, R4, R5)" in docs/design.md. A field is found by walking
 * the path one child at a time, because an element called ID also exists deeper in the file.
 */
final class DocumentContract {

  private static final String INVOICE_NS = "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2";
  private static final String CREDIT_NOTE_NS =
      "urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2";
  private static final String CAC =
      "urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2";
  private static final String CBC =
      "urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2";

  private static final Pattern TIN = Pattern.compile("[0-9]{9}");
  private static final Pattern DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
  private static final Pattern AMOUNT = Pattern.compile("[0-9]{1,13}(\\.[0-9]{1,2})?");
  private static final Pattern LETTER_OR_DIGIT = Pattern.compile("[A-Za-z0-9]");

  private final String companyTin;
  private final List<String> problems = new ArrayList<>();

  private DocumentContract(String companyTin) {
    this.companyTin = companyTin;
  }

  /** The document, or null with the reasons added to {@code problems}. */
  static SupplierDocument read(
      Element root, String fileName, String companyTin, List<String> problems) {
    var contract = new DocumentContract(companyTin);
    SupplierDocument document = contract.extract(root, fileName);
    problems.addAll(contract.problems);
    return contract.problems.isEmpty() ? document : null;
  }

  private SupplierDocument extract(Element root, String fileName) {
    DocumentType type = typeOf(root);
    if (type == null) {
      problems.add("The outermost element must be Invoice or CreditNote of UBL 2.1");
      return null;
    }
    String number = number(text(root, "ID", CBC), "ID");
    LocalDate date = date(text(root, "IssueDate", CBC));
    String currency = text(root, "DocumentCurrencyCode", CBC);
    if (currency != null && !currency.equals("LKR")) {
      problems.add("DocumentCurrencyCode must be LKR");
    }
    Element supplier = path(root, "AccountingSupplierParty", "Party");
    String name = name(textBelow(supplier, "PartyName", "Name"));
    String supplierTin = tin(textBelow(supplier, "PartyTaxScheme", "CompanyID"), "Supplier TIN");
    Element buyer = path(root, "AccountingCustomerParty", "Party");
    String buyerTin = tin(textBelow(buyer, "PartyTaxScheme", "CompanyID"), "Buyer TIN");
    if (buyerTin != null && !buyerTin.equals(companyTin)) {
      problems.add("The buyer is not this company");
    }
    Element totals = child(root, "LegalMonetaryTotal", CAC, true);
    BigDecimal net = amount(child(totals, "TaxExclusiveAmount", CBC, true), "TaxExclusiveAmount");
    BigDecimal vat =
        amount(child(child(root, "TaxTotal", CAC, true), "TaxAmount", CBC, true), "TaxAmount");
    checkInclusive(totals, net, vat);
    String credited = null;
    if (type == DocumentType.CREDIT_NOTE) {
      Element reference = path(root, "BillingReference", "InvoiceDocumentReference");
      credited = number(text(reference, "ID", CBC), "The invoice that the credit note reduces");
    }
    return problems.isEmpty()
        ? new SupplierDocument(fileName, type, number, date, supplierTin, name, net, vat, credited)
        : null;
  }

  private static DocumentType typeOf(Element root) {
    String name = root.getLocalName();
    String ns = root.getNamespaceURI();
    if ("Invoice".equals(name) && INVOICE_NS.equals(ns)) {
      return DocumentType.INVOICE;
    }
    if ("CreditNote".equals(name) && CREDIT_NOTE_NS.equals(ns)) {
      return DocumentType.CREDIT_NOTE;
    }
    return null;
  }

  /** Follows aggregate elements below {@code from}. Returns null after reporting what is wrong. */
  private Element path(Element from, String first, String second) {
    return child(child(from, first, CAC, true), second, CAC, true);
  }

  /** Text of the leaf at {@code from/middle/leaf}, with the middle one in the aggregate space. */
  private String textBelow(Element from, String middle, String leaf) {
    return text(child(from, middle, CAC, true), leaf, CBC);
  }

  private String text(Element parent, String name, String namespace) {
    Element element = child(parent, name, namespace, true);
    if (element == null) {
      return null;
    }
    if (hasElementChild(element)) {
      problems.add(name + " must hold text only");
      return null;
    }
    return element.getTextContent().strip();
  }

  /** The one child with this name, or null after reporting that it is missing or repeated. */
  private Element child(Element parent, String name, String namespace, boolean required) {
    if (parent == null) {
      return null;
    }
    Element found = null;
    int count = 0;
    for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element e
          && name.equals(e.getLocalName())
          && namespace.equals(e.getNamespaceURI())) {
        found = e;
        count++;
      }
    }
    if (count != 1 && required) {
      problems.add(
          name + " must appear exactly once at its place, and it appears " + count + " times");
    }
    return count == 1 ? found : null;
  }

  private static boolean hasElementChild(Element element) {
    for (Node n = element.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element) {
        return true;
      }
    }
    return false;
  }

  private String number(String text, String label) {
    if (text == null) {
      return null;
    }
    if (text.isEmpty() || text.length() > 40 || !LETTER_OR_DIGIT.matcher(text).find()) {
      problems.add(label + " must be up to 40 characters and have a letter (A to Z) or a digit");
      return null;
    }
    return text;
  }

  private String name(String text) {
    if (text != null && (text.isEmpty() || text.length() > 200)) {
      problems.add("The supplier name must be 1 to 200 characters");
      return null;
    }
    return text;
  }

  private String tin(String text, String label) {
    if (text == null) {
      return null;
    }
    if (!TIN.matcher(text).matches()) {
      problems.add(label + " must be 9 digits");
      return null;
    }
    return text;
  }

  private LocalDate date(String text) {
    if (text == null) {
      return null;
    }
    try {
      if (DATE.matcher(text).matches()) {
        return LocalDate.parse(text);
      }
    } catch (DateTimeParseException e) {
      // Reported below, like a text of the wrong shape.
    }
    problems.add("IssueDate must be a real date such as 2026-10-05");
    return null;
  }

  /** The amount rule of the purchase file, and the currency that every amount must name. */
  private BigDecimal amount(Element element, String label) {
    if (element == null) {
      return null;
    }
    if (!"LKR".equals(element.getAttribute("currencyID"))) {
      problems.add(label + " must say currencyID=\"LKR\"");
    }
    String text = element.getTextContent().strip();
    if (hasElementChild(element) || !AMOUNT.matcher(text).matches()) {
      problems.add(
          label + " must be an amount with at most 13 digits before the point and two after");
      return null;
    }
    BigDecimal value = new BigDecimal(text);
    if (value.signum() <= 0) {
      problems.add(label + " must be above zero");
      return null;
    }
    return value.setScale(2);
  }

  /** TaxInclusiveAmount is optional, but when it is there it must be net plus VAT. */
  private void checkInclusive(Element totals, BigDecimal net, BigDecimal vat) {
    if (totals == null) {
      return;
    }
    int count = 0;
    Element inclusive = null;
    for (Node n = totals.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element e
          && "TaxInclusiveAmount".equals(e.getLocalName())
          && CBC.equals(e.getNamespaceURI())) {
        inclusive = e;
        count++;
      }
    }
    if (count == 0) {
      return;
    }
    if (count > 1) {
      problems.add("TaxInclusiveAmount may appear only once");
      return;
    }
    BigDecimal total = amount(inclusive, "TaxInclusiveAmount");
    if (total != null && net != null && vat != null && total.compareTo(net.add(vat)) != 0) {
      problems.add("TaxInclusiveAmount must be the net amount plus the VAT amount");
    }
  }
}
