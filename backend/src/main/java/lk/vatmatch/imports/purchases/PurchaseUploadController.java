package lk.vatmatch.imports.purchases;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.YearMonth;
import java.util.regex.Pattern;
import lk.vatmatch.common.DemoCapacity;
import lk.vatmatch.common.DemoFullException;
import lk.vatmatch.common.LoggedErrors;
import lk.vatmatch.common.Problems;
import lk.vatmatch.history.Action;
import lk.vatmatch.history.History;
import lk.vatmatch.history.HistoryDetails;
import lk.vatmatch.imports.UploadGate;
import lk.vatmatch.runs.BusyException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * POST /api/months/{month}/purchases (operationId importPurchases). Reading comes first and holds
 * no transaction. The refusal event comes last, after the import's transaction has ended.
 */
@RestController
class PurchaseUploadController {

  private static final Logger log = LoggerFactory.getLogger(PurchaseUploadController.class);
  private static final Pattern MONTH = Pattern.compile("20\\d{2}-(0[1-9]|1[0-2])");

  private final UploadGate gate;
  private final PurchaseFileReader reader = new PurchaseFileReader();
  private final PurchaseImporter importer;
  private final History history;
  private final DemoCapacity capacity;

  PurchaseUploadController(
      UploadGate gate, PurchaseImporter importer, History history, DemoCapacity capacity) {
    this.gate = gate;
    this.importer = importer;
    this.history = history;
    this.capacity = capacity;
  }

  @PostMapping(
      path = "/api/months/{month}/purchases",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  ImportSummary upload(
      @PathVariable String month,
      @RequestParam("file") MultipartFile file,
      @RequestParam(name = "confirmedRemovals", required = false) Integer confirmedRemovals) {
    try (UploadGate.Place place = gate.enter()) {
      // Before the file is read or judged, so a refused request leaves no event (T21).
      capacity.requireRoomForAnEvent();
      if (!MONTH.matcher(month).matches()) {
        throw problem(
            HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "The month must look like 2026-10.");
      }
      if (confirmedRemovals != null && confirmedRemovals < 0) {
        throw problem(
            HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "confirmedRemovals cannot be below zero.");
      }
      String name = displayName(file.getOriginalFilename());
      PurchaseFile parsed;
      try {
        parsed = reader.read(file.getInputStream());
      } catch (FileRefusedException refused) {
        refuse(month, name, "FILE_REFUSED");
        throw problem(HttpStatus.BAD_REQUEST, "FILE_REFUSED", refused.getMessage());
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      try {
        ImportSummary summary =
            importer.save(YearMonth.parse(month), name, parsed, confirmedRemovals);
        return summary;
      } catch (RemovalsNotConfirmed question) {
        ProblemDetail body =
            Problems.of(
                HttpStatus.CONFLICT,
                "REMOVALS_NOT_CONFIRMED",
                "The file would remove "
                    + question.removals()
                    + " saved records that it no longer has. Send confirmedRemovals="
                    + question.removals()
                    + " to go ahead.");
        body.setProperty("removals", question.removals());
        body.setProperty("examples", question.examples());
        throw new ErrorResponseException(HttpStatus.CONFLICT, body, null);
      } catch (FileRefusedException refused) {
        // The demo's limits are checked after the lock, so this comes from the import itself.
        refuse(month, name, "FILE_REFUSED");
        throw problem(HttpStatus.BAD_REQUEST, "FILE_REFUSED", refused.getMessage());
      } catch (BusyException busy) {
        // Waiting for the lock is not a refused file, so it is not history.
        throw busy;
      } catch (DemoFullException full) {
        throw full;
      } catch (RuntimeException failed) {
        refuse(month, name, "UNEXPECTED_ERROR");
        throw failed;
      }
    }
  }

  /** Written after the import's transaction has ended, so it holds no lock and survives it. */
  private void refuse(String month, String fileName, String code) {
    try {
      history.recordRefusal(
          Action.IMPORT_REFUSED,
          new HistoryDetails(
              null, month, fileName, null, null, null, null, null, null, null, null, code, null,
              null, null, null, null, null, null, null, null));
    } catch (RuntimeException e) {
      log.error(
          "The history event of a refused import could not be saved",
          LoggedErrors.withoutMessages(e));
    }
  }

  private static ErrorResponseException problem(HttpStatus status, String code, String text) {
    return new ErrorResponseException(status, Problems.of(status, code, text), null);
  }

  /** The name is only displayed. The folders and control characters of a client are dropped. */
  static String displayName(String original) {
    String name = original == null ? "" : original;
    name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
    name = name.replaceAll("\\p{Cntrl}", "?").trim();
    if (name.length() > 200) {
      name = name.substring(0, 200);
    }
    return name.isEmpty() ? "purchases.csv" : name;
  }
}
