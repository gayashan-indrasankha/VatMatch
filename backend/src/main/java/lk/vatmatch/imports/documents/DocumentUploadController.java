package lk.vatmatch.imports.documents;

import java.io.IOException;
import java.io.UncheckedIOException;
import lk.vatmatch.common.DemoCapacity;
import lk.vatmatch.common.DemoFullException;
import lk.vatmatch.common.LoggedErrors;
import lk.vatmatch.common.Problems;
import lk.vatmatch.history.Action;
import lk.vatmatch.history.History;
import lk.vatmatch.history.HistoryDetails;
import lk.vatmatch.imports.UploadGate;
import lk.vatmatch.imports.purchases.FileRefusedException;
import lk.vatmatch.imports.purchases.ImportSummary;
import lk.vatmatch.runs.BusyException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * POST /api/supplier-documents (operationId importSupplierDocuments). Reading comes first and holds
 * no transaction. The refusal event comes last, after the import's transaction has ended.
 */
@RestController
class DocumentUploadController {

  private static final Logger log = LoggerFactory.getLogger(DocumentUploadController.class);

  private final UploadGate gate;
  private final SupplierDocumentReader reader = new SupplierDocumentReader();
  private final DocumentImporter importer;
  private final History history;
  private final DemoCapacity capacity;
  // The saved company row was checked against this setting when the application started.
  private final String companyTin;

  DocumentUploadController(
      UploadGate gate,
      DocumentImporter importer,
      History history,
      DemoCapacity capacity,
      @Value("${vatmatch.company.tin:}") String companyTin) {
    this.gate = gate;
    this.importer = importer;
    this.history = history;
    this.capacity = capacity;
    this.companyTin = companyTin;
  }

  @PostMapping(
      path = "/api/supplier-documents",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  ImportSummary upload(@RequestParam("file") MultipartFile file) {
    try (UploadGate.Place place = gate.enter()) {
      // Before the file is read or judged, so a refused request leaves no event (T21).
      capacity.requireRoomForAnEvent();
      String name = displayName(file.getOriginalFilename());
      DocumentUpload read;
      try {
        read = reader.read(file.getInputStream(), name, companyTin);
      } catch (FileRefusedException refused) {
        refuse(name, "FILE_REFUSED");
        throw new ErrorResponseException(
            HttpStatus.BAD_REQUEST,
            Problems.of(HttpStatus.BAD_REQUEST, "FILE_REFUSED", refused.getMessage()),
            null);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      try {
        return importer.save(name, read);
      } catch (FileRefusedException refused) {
        // The demo's limits are checked after the lock, so this comes from the import itself.
        refuse(name, "FILE_REFUSED");
        throw new ErrorResponseException(
            HttpStatus.BAD_REQUEST,
            Problems.of(HttpStatus.BAD_REQUEST, "FILE_REFUSED", refused.getMessage()),
            null);
      } catch (BusyException busy) {
        // Waiting for the lock is not a refused file, so it is not history.
        throw busy;
      } catch (DemoFullException full) {
        throw full;
      } catch (RuntimeException failed) {
        refuse(name, "UNEXPECTED_ERROR");
        throw failed;
      }
    }
  }

  /** Written after the import's transaction has ended, so it holds no lock and survives it. */
  private void refuse(String fileName, String code) {
    try {
      history.recordRefusal(
          Action.IMPORT_REFUSED,
          new HistoryDetails(
              null, null, fileName, null, null, null, null, null, null, null, null, code, null,
              null, null, null, null, null, null, null, null));
    } catch (RuntimeException e) {
      log.error(
          "The history event of a refused import could not be saved",
          LoggedErrors.withoutMessages(e));
    }
  }

  /** The name is only displayed. The folders and control characters of a client are dropped. */
  static String displayName(String original) {
    String name = original == null ? "" : original;
    name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
    name = name.replaceAll("\\p{Cntrl}", "?").trim();
    if (name.length() > 200) {
      name = name.substring(0, 200);
    }
    return name.isEmpty() ? "supplier-documents.zip" : name;
  }
}
