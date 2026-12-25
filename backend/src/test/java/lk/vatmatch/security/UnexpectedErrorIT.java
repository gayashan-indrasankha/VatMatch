package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;

import io.swagger.v3.oas.annotations.Hidden;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import lk.vatmatch.DatabaseTestBase;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * T18 for the failure that nobody planned: a database error that says SQL and a value. The answer
 * must be the plain UNEXPECTED_ERROR problem. T19 is the log: it names the kinds and the places,
 * and has no value from the "Detail" line.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"vatmatch.demo=false", "vatmatch.test.fail-unexpectedly=true"})
@Import(UnexpectedErrorIT.Fails.class)
@ExtendWith(OutputCaptureExtension.class)
class UnexpectedErrorIT extends DatabaseTestBase {

  private static final String TIN = "999777555";
  private static final String SQL = "INSERT INTO supplier (tin, name) VALUES (?, ?)";

  /** Stands in for an endpoint whose query failed. Only exists in this test. */
  @Hidden
  @RestController
  @ConditionalOnProperty("vatmatch.test.fail-unexpectedly")
  static class Fails {
    @PostMapping("/api/demo/reset")
    void fail() {
      // What PostgreSQL and Spring really put together for a duplicate key.
      throw new DuplicateKeyException(
          "PreparedStatementCallback; SQL ["
              + SQL
              + "]; ERROR: duplicate key value violates unique constraint \"supplier_pkey\"\n"
              + "  Detail: Key (tin)=("
              + TIN
              + ") already exists.",
          new SQLException(
              "ERROR: duplicate key value violates unique constraint \"supplier_pkey\"\n"
                  + "  Detail: Key (tin)=("
                  + TIN
                  + ") already exists.",
              "23505"));
    }
  }

  @LocalServerPort int port;

  private HttpResponse<String> fail() throws Exception {
    Http http = new Http(port);
    return http.json("POST", "/api/demo/reset", http.signIn("preparer", PREPARER_PASSWORD), "{}");
  }

  @Test
  @Tag("T18")
  void answersAnUnplannedDatabaseErrorWithTheUnexpectedErrorProblemAndNothingElse()
      throws Exception {
    HttpResponse<String> answer = fail();

    assertThat(answer.statusCode()).isEqualTo(500);
    assertThat(answer.headers().firstValue("Content-Type").orElse(""))
        .startsWith("application/problem+json");
    assertThat(answer.body()).contains("\"code\":\"UNEXPECTED_ERROR\"");
    assertThat(answer.body())
        .doesNotContainIgnoringCase("insert")
        .doesNotContainIgnoringCase("supplier")
        .doesNotContainIgnoringCase("duplicate")
        .doesNotContainIgnoringCase("sql")
        .doesNotContain(TIN)
        .doesNotContain("lk.vatmatch")
        .doesNotContain("org.springframework")
        .doesNotContain("SQLException");
  }

  @Test
  @Tag("T19")
  void logsTheKindAndPlaceOfAnUnexpectedErrorButNoValueFromItsMessage(CapturedOutput output)
      throws Exception {
    fail();

    assertThat(output.getAll()).contains("An unexpected error ended a request");
    assertThat(output.getAll()).doesNotContain(TIN);
    assertThat(output.getAll()).doesNotContain("duplicate key value");
    assertThat(output.getAll()).contains("DuplicateKeyException").contains("SQLException");
    assertThat(output.getAll()).contains("UnexpectedErrorIT$Fails.fail");
  }
}
