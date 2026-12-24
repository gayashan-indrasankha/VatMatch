package lk.vatmatch.imports.documents;

import java.io.IOException;

/** More bytes were read than an upload may have. */
final class UploadTooBig extends IOException {
  UploadTooBig() {
    super("The upload is too big");
  }
}
