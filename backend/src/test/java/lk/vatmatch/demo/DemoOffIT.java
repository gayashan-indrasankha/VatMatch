package lk.vatmatch.demo;

import static org.assertj.core.api.Assertions.assertThat;

import lk.vatmatch.imports.ImportTestBase;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

/**
 * Without demo mode nothing of the demo answers, and nothing of it exists in the application. The
 * annotations are those of ImportDocumentsIT, so that both use one Spring context.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "vatmatch.demo=false")
@Tag("R19")
class DemoOffIT extends ImportTestBase {

  @Autowired ApplicationContext context;

  @Test
  void hasNoDemoBeansAndAnswers404ToEveryDemoRequestEvenToASignedInPreparer() throws Exception {
    assertThat(context.getBeanNamesForType(DemoReset.class)).isEmpty();
    assertThat(context.getBeanNamesForType(DemoController.class)).isEmpty();
    var api = new lk.vatmatch.support.ApiClient(port, json);
    var session = api.signIn("preparer", PREPARER_PASSWORD);

    assertThat(api.get(session, "/api/demo/samples").status()).isEqualTo(404);
    assertThat(api.get(session, "/api/demo/samples/purchases.csv").status()).isEqualTo(404);
    assertThat(api.postJson(session, "/api/demo/reset", null, "").status()).isEqualTo(404);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM audit_event WHERE action = 'DEMO_RESET'", Integer.class))
        .isZero();
  }
}
