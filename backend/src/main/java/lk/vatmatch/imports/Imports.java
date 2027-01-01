package lk.vatmatch.imports;

import java.io.ByteArrayInputStream;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import lk.vatmatch.imports.documents.DocumentImporter;
import lk.vatmatch.imports.documents.DocumentUpload;
import lk.vatmatch.imports.documents.SupplierDocumentReader;
import lk.vatmatch.imports.purchases.PurchaseFile;
import lk.vatmatch.imports.purchases.PurchaseFileReader;
import lk.vatmatch.imports.purchases.PurchaseImporter;
import lk.vatmatch.runs.Runs;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * What the demo may do with the importers: read a month of files, and save it in the name of a
 * preparer, inside a transaction that the demo reset already started. The files go through the same
 * readers and importers as an upload, so a reset cannot load what an upload would refuse.
 */
@Service
public class Imports {

  private final PurchaseImporter purchases;
  private final DocumentImporter documents;
  private final Runs runs;
  // The saved company row was checked against this setting when the application started.
  private final String companyTin;

  Imports(
      PurchaseImporter purchases,
      DocumentImporter documents,
      Runs runs,
      @Value("${vatmatch.company.tin:}") String companyTin) {
    this.purchases = purchases;
    this.documents = documents;
    this.runs = runs;
    this.companyTin = companyTin;
  }

  /** A month of files that were read and checked, and are ready to be saved. */
  public record ReadMonth(
      YearMonth month,
      String purchasesName,
      PurchaseFile purchases,
      List<String> documentNames,
      List<DocumentUpload> documents) {}

  /** Reads the files. It holds no transaction. A refused file throws, as it does for an upload. */
  public ReadMonth read(YearMonth month, byte[] purchasesCsv, List<byte[]> documentZips) {
    String purchasesName = "purchases-" + month + ".csv";
    PurchaseFile file = new PurchaseFileReader().read(new ByteArrayInputStream(purchasesCsv));
    List<String> names = new ArrayList<>();
    List<DocumentUpload> uploads = new ArrayList<>();
    var reader = new SupplierDocumentReader();
    for (int i = 0; i < documentZips.size(); i++) {
      String name = "supplier-documents-" + month + "-" + (i + 1) + ".zip";
      names.add(name);
      uploads.add(reader.read(new ByteArrayInputStream(documentZips.get(i)), name, companyTin));
    }
    return new ReadMonth(month, purchasesName, file, names, uploads);
  }

  /** Takes the lock on the company row, as every import and approval does. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void lockCompany() {
    runs.lockCompany();
  }

  /** Empties the tables, with the busy answer when a table lock is not free in time. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void truncate(String tables) {
    runs.truncate(tables);
  }

  /**
   * Saves the purchase file first and then the documents, one run for each, in the name of whoever
   * is signed in, as an upload is.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void save(ReadMonth month) {
    purchases.save(month.month(), month.purchasesName(), month.purchases(), null);
    for (int i = 0; i < month.documents().size(); i++) {
      documents.save(month.documentNames().get(i), month.documents().get(i));
    }
  }
}
