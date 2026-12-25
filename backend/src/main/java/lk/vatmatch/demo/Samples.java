package lk.vatmatch.demo;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * The two files a visitor can download. They are copies of docs/samples, and DemoIT checks that the
 * bytes are the same. The name from the address is only compared with this list, and never used as
 * a path.
 */
@Component
@ConditionalOnDemo
class Samples {

  record Sample(String name, String description, long bytes) {}

  private record Known(String name, String description) {}

  private static final List<Known> KNOWN =
      List.of(
          new Known(
              "purchases.csv",
              "Twelve purchase records for October 2026. Upload them for October 2026."),
          new Known(
              "supplier-documents.zip",
              "Thirteen supplier invoices and one credit note for October 2026. Upload them after"
                  + " the purchase records, or before."));

  List<Sample> list() {
    return KNOWN.stream()
        .map(k -> new Sample(k.name(), k.description(), read(k.name()).length))
        .toList();
  }

  /** The bytes of a sample, or nothing when the name is not one of the list. */
  Optional<byte[]> find(String name) {
    return KNOWN.stream().anyMatch(k -> k.name().equals(name))
        ? Optional.of(read(name))
        : Optional.empty();
  }

  private static byte[] read(String name) {
    try (InputStream in = new ClassPathResource("demo/samples/" + name).getInputStream()) {
      return in.readAllBytes();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
