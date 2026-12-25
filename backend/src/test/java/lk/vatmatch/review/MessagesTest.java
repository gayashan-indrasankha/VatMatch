package lk.vatmatch.review;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The sentences of the table "Say why" in docs/design.md, one test line for each reason. */
@Tag("R11")
class MessagesTest {

  private static BigDecimal rupees(String text) {
    return new BigDecimal(text);
  }

  private static Messages.Invoice invoice(
      String number, String net, String vat, String netLeft, String vatLeft) {
    return new Messages.Invoice(number, rupees(netLeft), rupees(vatLeft), rupees(net), rupees(vat));
  }

  private static String say(String reason, String differs, Messages.Invoice invoice, String other) {
    return Messages.of(reason, differs, rupees("16500.00"), rupees("2970.00"), invoice, other);
  }

  @Test
  void writesTheThreeMatchedSentences() {
    var kandy = invoice("26OCT_KAN_00126", "1.00", "1.00", "1.00", "1.00");
    var colombo = invoice("26OCT_COL_00131", "1.00", "1.00", "1.00", "1.00");

    assertThat(say("SAME_NUMBER", null, kandy, null))
        .isEqualTo("The number and amounts are the same.");
    assertThat(say("SHORT_NUMBER", null, kandy, null))
        .isEqualTo("Your number is a short form of 26OCT_KAN_00126, and the amounts agree.");
    assertThat(say("MISTYPED_NUMBER", null, colombo, null))
        .isEqualTo(
            "Your number is one slip away from 26OCT_COL_00131, the only invoice with this"
                + " amount.");
  }

  @Test
  void namesTheAmountsThatDifferWithGroupsOfThousands() {
    var supplier = invoice("A-1", "15000.00", "2700.00", "15000.00", "2700.00");

    assertThat(say("AMOUNTS_DIFFER", "NET", supplier, null))
        .isEqualTo("The number fits, but the supplier says Rs 15,000.00 and you say Rs 16,500.00.");
    assertThat(say("AMOUNTS_DIFFER", "VAT", supplier, null))
        .isEqualTo(
            "The number fits, but the supplier says Rs 2,700.00 VAT and you say Rs 2,970.00 VAT.");
    assertThat(say("AMOUNTS_DIFFER", "BOTH", supplier, null))
        .isEqualTo(
            "The number fits, but the supplier says Rs 15,000.00 net and Rs 2,700.00 VAT, and you"
                + " say Rs 16,500.00 net and Rs 2,970.00 VAT.");
  }

  @Test
  void namesTheNetAmountThatACreditNoteTookOff() {
    var supplier = invoice("A-1", "20000.00", "3600.00", "15000.00", "2700.00");

    assertThat(say("CREDIT_NOTE_NOT_DEDUCTED", null, supplier, null))
        .isEqualTo(
            "A credit note took Rs 5,000.00 off this invoice. Your record has the full amount.");
  }

  @Test
  void namesTheRecordThatAlreadyUsesTheInvoice() {
    var supplier = invoice("A-1", "1.00", "1.00", "1.00", "1.00");

    assertThat(say("INVOICE_ALREADY_USED", null, supplier, "PV-1001"))
        .isEqualTo("PV-1001 already uses this invoice.");
    assertThat(say("INVOICE_ALREADY_USED", null, supplier, null))
        .isEqualTo("Another record already uses this invoice.");
  }

  @Test
  void writesTheUnclearAndNotReportedSentences() {
    assertThat(say("SEVERAL_INVOICES_FIT", null, null, null))
        .isEqualTo("More than one invoice fits this record.");
    assertThat(say("SEVERAL_RECORDS_FIT", null, null, null))
        .isEqualTo("More than one of your records could be this invoice.");
    assertThat(say("NUMBER_AND_AMOUNT_DISAGREE", null, null, null))
        .isEqualTo("The number points to one invoice and the amount to another.");
    assertThat(say("OTHER_SUPPLIER_FITS", null, null, null))
        .isEqualTo("Another supplier has an invoice with this number and amount.");
    assertThat(say("ONLY_AMOUNT_FITS", null, null, null))
        .isEqualTo("An invoice has this amount, but its number is different.");
    assertThat(say("NOTHING_FOUND", null, null, null))
        .isEqualTo("No invoice fits. Check your record first, then ask the supplier.");
  }

  @Test
  void hasASentenceForEveryReasonOfTheContract() {
    for (Reason reason : Reason.values()) {
      var supplier = invoice("A-1", "20.00", "3.00", "10.00", "2.00");
      assertThat(Messages.of(reason.name(), "NET", rupees("1.00"), rupees("1.00"), supplier, "X"))
          .as(reason.name())
          .isNotBlank();
    }
  }

  @Test
  @Tag("R12")
  void writesTheSupplierListSentencesToTheSupplier() {
    assertThat(
            Messages.forSupplier(
                "AMOUNTS_DIFFER",
                rupees("15000.00"),
                rupees("2700.00"),
                rupees("16500.00"),
                rupees("2970.00")))
        .isEqualTo(
            "You reported Rs 15,000.00 net and Rs 2,700.00 VAT, with credit notes taken off."
                + " We recorded Rs 16,500.00 and Rs 2,970.00. Please check this invoice.");
    assertThat(Messages.forSupplier("NOTHING_FOUND", null, null, rupees("1.00"), rupees("1.00")))
        .isEqualTo(
            "We recorded this invoice, but we found nothing like it in what you reported."
                + " Please check whether you reported it.");
  }

  @Test
  @Tag("R12")
  void hasNoSupplierSentenceForAReasonTheSupplierCannotAct() {
    org.assertj.core.api.Assertions.assertThatThrownBy(() ->
            Messages.forSupplier(
                "CREDIT_NOTE_NOT_DEDUCTED",
                rupees("1.00"),
                rupees("1.00"),
                rupees("1.00"),
                rupees("1.00")))
        .isInstanceOf(IllegalStateException.class);
  }
}
