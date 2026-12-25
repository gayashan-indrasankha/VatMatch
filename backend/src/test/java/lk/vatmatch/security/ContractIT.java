package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import lk.vatmatch.DatabaseTestBase;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.json.JsonMapper;

/**
 * The server keeps the promise of docs/api.yaml (Q4, and the contract row of docs/quality.md). The
 * comparison is in {@link ContractComparer}. Here it runs against the real server description, and
 * the error answers that the description cannot show are checked by calling the server. Demo mode
 * is on, because the endpoints of the demo exist only then.
 */
@SpringBootTest(properties = "vatmatch.demo=true")
@AutoConfigureMockMvc
class ContractIT extends DatabaseTestBase {

  @Autowired MockMvc mvc;
  @Autowired JsonMapper json;

  /** Tests run in backend/, and the contract is in docs/ of the repository. */
  static Map<String, Object> contract() throws IOException {
    return new Yaml().load(Files.readString(Path.of("..", "docs", "api.yaml")));
  }

  @Test
  @Tag("R17")
  @SuppressWarnings("unchecked")
  void everyEndpointOfTheServerIsDescribedInTheContractWithTheSameShape() throws Exception {
    String description =
        mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();
    Map<String, Object> server = json.readValue(description, Map.class);

    List<String> differences = new ContractComparer(contract(), server).differences();

    assertThat(differences).isEmpty();
    assertThat(((Map<String, Object>) server.get("paths")).keySet())
        .as("the server describes at least the endpoints of sign-in and info")
        .contains("/api/info", "/api/login", "/api/logout", "/api/me");
  }

  @Test
  @Tag("R17")
  @SuppressWarnings("unchecked")
  void everyErrorAnswerHasTheFieldsAndACodeOfTheProblemSchema() throws Exception {
    Map<String, Object> schemas =
        (Map<String, Object>) ((Map<String, Object>) contract().get("components")).get("schemas");
    Map<String, Object> problem = (Map<String, Object>) schemas.get("Problem");
    List<String> codes =
        (List<String>)
            ((Map<String, Object>) ((Map<String, Object>) problem.get("properties")).get("code"))
                .get("enum");
    List<String> required = (List<String>) problem.get("required");
    MockHttpSession preparer = SignIn.as(mvc, "demo-preparer", "demo-preparer-pass");

    List<MockHttpServletResponse> answers =
        List.of(
            mvc.perform(get("/api/me")).andReturn().getResponse(),
            mvc.perform(get("/api/nothing").session(preparer)).andReturn().getResponse(),
            mvc.perform(
                    post("/api/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"a\",\"password\":\"b\"}"))
                .andReturn()
                .getResponse(),
            mvc.perform(
                    post("/api/login")
                        .with(SignIn.csrf(mvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"a\",\"password\":\"b\"}"))
                .andReturn()
                .getResponse(),
            mvc.perform(
                    post("/api/login")
                        .with(SignIn.csrf(mvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{"))
                .andReturn()
                .getResponse(),
            mvc.perform(get("/api/demo/samples/x").session(preparer)).andReturn().getResponse());

    assertThat(answers)
        .extracting(MockHttpServletResponse::getStatus)
        .containsExactly(401, 403, 403, 401, 400, 404);
    for (MockHttpServletResponse answer : answers) {
      Map<String, Object> body = json.readValue(answer.getContentAsString(), Map.class);
      assertThat(answer.getContentType()).startsWith("application/problem+json");
      assertThat(body.keySet()).containsAll(required);
      assertThat(codes).contains((String) body.get("code"));
      assertThat(body.get("status")).isEqualTo(answer.getStatus());
    }
    assertThat(answers)
        .extracting(a -> json.readValue(a.getContentAsString(), Map.class).get("code"))
        .containsExactly(
            "NOT_SIGNED_IN",
            "WRONG_ROLE",
            "CSRF_TOKEN_MISSING",
            "NOT_SIGNED_IN",
            "INVALID_REQUEST",
            "NOT_FOUND");
  }
}
