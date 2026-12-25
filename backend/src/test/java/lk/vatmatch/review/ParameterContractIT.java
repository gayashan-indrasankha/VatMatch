package lk.vatmatch.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.json.JsonMapper;

/**
 * The review endpoints read page, size and approved as text, so an empty value can be refused. The
 * server's own description must still say what docs/api.yaml says: whole numbers and true or false.
 */
@SpringBootTest(properties = "vatmatch.demo=false")
@AutoConfigureMockMvc
@Tag("T10")
class ParameterContractIT extends lk.vatmatch.DatabaseTestBase {

  @Autowired MockMvc mvc;
  @Autowired JsonMapper json;

  private static final List<String> PATHS =
      List.of(
          "/api/months/{month}/records",
          "/api/imports",
          "/api/imports/{id}/problems",
          "/api/unrecorded-invoices",
          "/api/waiting-credit-notes",
          "/api/approvals/changed-later");

  @SuppressWarnings("unchecked")
  private static Map<String, Object> map(Object value) {
    return (Map<String, Object>) value;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> resolve(
      Map<String, Object> contract, Map<String, Object> item) {
    Object ref = item.get("$ref");
    if (ref == null) {
      return item;
    }
    Map<String, Object> at = contract;
    for (String part : ((String) ref).substring(2).split("/")) {
      at = (Map<String, Object>) at.get(part);
    }
    return at;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Map<String, Object>> byName(
      Map<String, Object> contract, Object list) {
    Map<String, Map<String, Object>> found = new java.util.TreeMap<>();
    if (list instanceof List<?> items) {
      for (Object item : items) {
        Map<String, Object> parameter = resolve(contract, (Map<String, Object>) item);
        found.put((String) parameter.get("name"), parameter);
      }
    }
    return found;
  }

  private static String describe(Map<String, Object> contract, Map<String, Object> parameter) {
    Map<String, Object> schema = resolve(contract, map(parameter.get("schema")));
    return schema.get("type")
        + " min="
        + schema.get("minimum")
        + " max="
        + schema.get("maximum")
        + " default="
        + schema.get("default");
  }

  @Test
  @SuppressWarnings("unchecked")
  void describesPageSizeAndApprovedAsTheContractDoes() throws Exception {
    Map<String, Object> contract =
        new Yaml().load(Files.readString(Path.of("..", "docs", "api.yaml")));
    Map<String, Object> server =
        json.readValue(
            mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString(),
            Map.class);

    List<String> differences = new ArrayList<>();
    for (String path : PATHS) {
      Map<String, Object> contractPath = map(map(contract.get("paths")).get(path));
      Map<String, Object> serverPath = map(map(server.get("paths")).get(path));
      var wanted = byName(contract, map(contractPath.get("get")).get("parameters"));
      var got = byName(server, map(serverPath.get("get")).get("parameters"));
      for (String name : List.of("page", "size", "approved")) {
        if (!wanted.containsKey(name)) {
          continue;
        }
        String expected = describe(contract, wanted.get(name));
        String actual = got.containsKey(name) ? describe(server, got.get(name)) : "missing";
        if (!expected.equals(actual)) {
          differences.add(path + " " + name + ": server " + actual + ", contract " + expected);
        }
      }
    }

    assertThat(differences).isEmpty();
  }
}
