package lk.vatmatch.demo;

import java.util.List;
import lk.vatmatch.common.Problems;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The three demo requests of docs/api.yaml: listSamples, downloadSample and resetDemo. */
@RestController
@ConditionalOnDemo
class DemoController {

  private final Samples samples;
  private final DemoReset reset;

  DemoController(Samples samples, DemoReset reset) {
    this.samples = samples;
    this.reset = reset;
  }

  @GetMapping(path = "/api/demo/samples", produces = MediaType.APPLICATION_JSON_VALUE)
  List<Samples.Sample> list() {
    return samples.list();
  }

  @GetMapping(
      path = "/api/demo/samples/{name}",
      produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
  ResponseEntity<byte[]> download(@PathVariable String name) {
    byte[] bytes =
        samples
            .find(name)
            .orElseThrow(() ->
                new ErrorResponseException(
                    HttpStatus.NOT_FOUND,
                    Problems.of(
                        HttpStatus.NOT_FOUND,
                        "NOT_FOUND",
                        "There is no sample file with this name."),
                    null));
    return ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_OCTET_STREAM)
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(name).build().toString())
        .body(bytes);
  }

  @PostMapping("/api/demo/reset")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void reset() {
    reset.byVisitor();
  }
}
