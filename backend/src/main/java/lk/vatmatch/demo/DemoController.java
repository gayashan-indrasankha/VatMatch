package lk.vatmatch.demo;

import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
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

  // No produces here: it would turn an Accept header such as application/json into a 406, and
  // docs/api.yaml names only 200, 401 and 404. The annotation only describes the file.
  @ApiResponse(
      responseCode = "200",
      description = "The file",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_OCTET_STREAM_VALUE,
              schema = @Schema(type = "string", format = "binary")))
  @GetMapping(path = "/api/demo/samples/{name}")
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
