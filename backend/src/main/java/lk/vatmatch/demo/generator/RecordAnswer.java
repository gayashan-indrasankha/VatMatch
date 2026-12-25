package lk.vatmatch.demo.generator;

/**
 * The right answer for one purchase record.
 *
 * @param supplierTin the supplier of the invoice that the record is about, or null when there is
 *     none
 * @param invoiceNumber the number of that invoice as the supplier wrote it, or null
 * @param partnerRef for a record that was entered twice, the reference of the other one, else null
 */
public record RecordAnswer(
    String recordRef,
    CaseKind kind,
    RightAnswer answer,
    String supplierTin,
    String invoiceNumber,
    String partnerRef) {}
