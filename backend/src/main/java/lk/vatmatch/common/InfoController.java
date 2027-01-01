package lk.vatmatch.common;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.info.BuildProperties;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class InfoController {

  private final BuildProperties build;
  private final String commit;
  private final boolean demo;
  private final boolean mail;

  InfoController(
      BuildProperties build,
      @Value("${vatmatch.commit:unknown}") String commit,
      @Value("${vatmatch.demo:false}") String demo,
      @Value("${spring.mail.host:}") String mailHost) {
    this.build = build;
    this.commit = commit;
    // Read as ConditionalOnDemo does: only "true" (any case) is demo mode, not "on" or "1".
    this.demo = "true".equalsIgnoreCase(demo);
    // The same condition as in the package mail, which common may not use.
    this.mail = !mailHost.isBlank();
  }

  @GetMapping(path = "/api/info", produces = MediaType.APPLICATION_JSON_VALUE)
  Info info() {
    return new Info(build.getVersion(), commit, demo, mail, demo ? DemoAccounts.ALL : List.of());
  }
}
