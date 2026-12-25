package lk.vatmatch.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import lk.vatmatch.DatabaseTestBase;
import lk.vatmatch.support.ApiClient;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.json.JsonMapper;

/**
 * Only "true" is demo mode. With "on" (which a boolean setting would read as true) every part
 * agrees that it is off: no demo accounts, nothing about the demo in /api/info, no demo endpoint.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "vatmatch.demo=on")
@Tag("R19")
class DemoModeOnIT extends DatabaseTestBase {

  @LocalServerPort int port;
  @Autowired JsonMapper json;

  @Test
  void treatsOnAsDemoOffInTheAccountsTheInfoAndTheEndpoints() throws Exception {
    var api = new ApiClient(port, json);

    var info = api.get(api.signIn("preparer", PREPARER_PASSWORD), "/api/info");

    assertThat(info.body().path("demo").asBoolean()).isFalse();
    assertThat(info.body().path("demoAccounts").size()).isZero();
    assertThatThrownBy(() -> api.signIn("demo-preparer", "demo-preparer-pass"))
        .isInstanceOf(AssertionError.class);
    assertThat(api.get(api.signIn("approver", APPROVER_PASSWORD), "/api/demo/samples").status())
        .isEqualTo(404);
  }
}
