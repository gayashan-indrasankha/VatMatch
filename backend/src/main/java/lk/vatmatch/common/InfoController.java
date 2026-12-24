package lk.vatmatch.common;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.info.BuildProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class InfoController {

  private final BuildProperties build;
  private final String commit;
  private final boolean demo;

  InfoController(
      BuildProperties build,
      @Value("${vatmatch.commit:unknown}") String commit,
      @Value("${vatmatch.demo:false}") boolean demo) {
    this.build = build;
    this.commit = commit;
    this.demo = demo;
  }

  @GetMapping("/api/info")
  Info info() {
    // The demo accounts are added by the demo package, in its own task.
    return new Info(build.getVersion(), commit, demo, List.of());
  }
}
