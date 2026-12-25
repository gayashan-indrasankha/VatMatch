package lk.vatmatch.evaluation;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lk.vatmatch.demo.generator.GeneratedDocument;
import lk.vatmatch.demo.generator.GeneratedMonth;
import lk.vatmatch.demo.generator.GeneratedRecord;
import lk.vatmatch.demo.generator.InvoiceKey;
import lk.vatmatch.demo.generator.RecordAnswer;
import lk.vatmatch.matching.InvoiceLine;
import lk.vatmatch.matching.PurchaseLine;

/**
 * One generated month as the methods see it. The records and invoices are built once, and every
 * method gets these same lists. The ids of records are 1, 2, 3 in the order of the file. The ids of
 * invoices are 1, 2, 3 in the order of the documents.
 */
record MonthData(
    List<PurchaseLine> records,
    List<InvoiceLine> invoices,
    Map<Long, RecordAnswer> answers,
    Map<Long, InvoiceKey> keys,
    Map<String, Long> idByRef) {

  /**
   * Builds the lines straight from the generated month. Credit notes are taken off their invoice by
   * supplier and exact number. The upload code is not used, because it is tested elsewhere and a
   * zip holds only 5,000 files.
   */
  static MonthData of(GeneratedMonth month) {
    List<GeneratedDocument> invoiceDocuments = new ArrayList<>();
    Map<InvoiceKey, BigDecimal[]> credit = new HashMap<>();
    for (GeneratedDocument d : month.documents()) {
      if (d.creditNote()) {
        BigDecimal[] sum =
            credit.computeIfAbsent(
                new InvoiceKey(d.supplierTin(), d.creditedNumber()),
                k -> new BigDecimal[] {BigDecimal.ZERO, BigDecimal.ZERO});
        sum[0] = sum[0].add(d.net());
        sum[1] = sum[1].add(d.vat());
      } else {
        invoiceDocuments.add(d);
      }
    }
    List<InvoiceLine> invoices = new ArrayList<>();
    Map<Long, InvoiceKey> keys = new HashMap<>();
    for (GeneratedDocument d : invoiceDocuments) {
      long id = invoices.size() + 1;
      BigDecimal[] off =
          credit.getOrDefault(
              new InvoiceKey(d.supplierTin(), d.number()),
              new BigDecimal[] {BigDecimal.ZERO, BigDecimal.ZERO});
      invoices.add(
          new InvoiceLine(
              id,
              d.supplierTin(),
              d.number(),
              d.net(),
              d.vat(),
              d.net().subtract(off[0]),
              d.vat().subtract(off[1]),
              false));
      keys.put(id, new InvoiceKey(d.supplierTin(), d.number()));
    }
    List<PurchaseLine> records = new ArrayList<>();
    Map<Long, RecordAnswer> answers = new HashMap<>();
    Map<String, Long> idByRef = new HashMap<>();
    for (int i = 0; i < month.records().size(); i++) {
      GeneratedRecord r = month.records().get(i);
      long id = i + 1;
      records.add(
          new PurchaseLine(
              id,
              r.recordRef(),
              r.supplierTin(),
              r.invoiceNumber(),
              r.invoiceDate(),
              r.net(),
              r.vat()));
      answers.put(id, month.answers().get(i));
      idByRef.put(r.recordRef(), id);
    }
    return new MonthData(
        List.copyOf(records),
        List.copyOf(invoices),
        Map.copyOf(answers),
        Map.copyOf(keys),
        Map.copyOf(idByRef));
  }
}
