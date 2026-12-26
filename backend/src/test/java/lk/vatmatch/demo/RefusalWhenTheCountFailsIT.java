package lk.vatmatch.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lk.vatmatch.DatabaseTestBase;
import lk.vatmatch.common.DemoAccounts;
import lk.vatmatch.history.EventLimit;
import lk.vatmatch.support.ApiClient;
import lk.vatmatch.support.ApiClient.Session;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A count of the history that fails behaves like a refusal event that cannot be saved: the answer
 * of the refusal stays, and nothing turns it into a 500 (T19, T21). The count fails only outside a
 * transaction, which is where the refusals ask for room. The approval itself still counts under its
 * lock.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "vatmatch.demo=true")
@Tag("T21")
class RefusalWhenTheCountFailsIT extends DatabaseTestBase {

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;
  @Autowired JsonMapper json;
  @MockitoSpyBean EventLimit limit;

  private ApiClient api;
  private Session preparer;
  private Session approver;

  @BeforeEach
  void failTheCountOutsideATransaction() throws Exception {
    api = new ApiClient(port, json);
    preparer = api.signIn("demo-preparer", DemoAccounts.PREPARER.password());
    approver = api.signIn("demo-approver", DemoAccounts.APPROVER.password());
    assertThat(api.postJson(preparer, "/api/demo/reset", null, "").status()).isEqualTo(204);
    doAnswer(
            call -> {
              if (!TransactionSynchronizationManager.isActualTransactionActive()) {
                throw new DataAccessResourceFailureException("the count failed");
              }
              return call.callRealMethod();
            })
        .when(limit)
        .requireRoom();
  }

  private List<Long> ids() throws Exception {
    JsonNode list = api.get(approver, "/api/months/2026-09/record-ids").body();
    List<Long> ids = new ArrayList<>();
    list.path("recordIds").forEach(id -> ids.add(id.asLong()));
    return ids;
  }

  @Test
  void anOutdatedApprovalStaysA409() throws Exception {
    var answer = api.approve(approver, UUID.randomUUID(), 1, ids());

    assertThat(answer.status()).isEqualTo(409);
  }

  @Test
  void aRefusedRoleStaysA403() throws Exception {
    var answer = api.approve(preparer, UUID.randomUUID(), 1, ids());

    assertThat(answer.status()).isEqualTo(403);
  }
}
