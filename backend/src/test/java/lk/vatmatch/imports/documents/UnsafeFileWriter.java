package lk.vatmatch.imports.documents;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Writes a file under a name from the upload. A test must find it. */
class UnsafeFileWriter {

  void save(String nameFromTheZip, byte[] content) throws IOException {
    Files.write(Path.of(nameFromTheZip), content);
  }
}
