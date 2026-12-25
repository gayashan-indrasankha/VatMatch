package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/** The comparison must find each kind of difference, or ContractIT could pass by seeing nothing. */
class ContractComparerTest {

  private static final String CONTRACT =
      """
      paths:
        /api/things/{id}:
          parameters:
            - $ref: '#/components/parameters/Id'
          get:
            parameters:
              - { name: page, in: query, schema: { type: integer } }
            responses:
              '200':
                content:
                  application/json:
                    schema: { $ref: '#/components/schemas/Thing' }
              '401': { description: x }
          post:
            requestBody:
              content:
                application/json:
                  schema: { $ref: '#/components/schemas/Thing' }
            responses:
              '201': { description: made }
      components:
        parameters:
          Id: { name: id, in: path, schema: { type: integer } }
        schemas:
          Role: { type: string, enum: [PREPARER, APPROVER] }
          Thing:
            type: object
            properties:
              name: { type: string }
              role: { $ref: '#/components/schemas/Role' }
              tags: { type: array, items: { type: string } }
      """;

  private static Map<String, Object> yaml(String text) {
    return new Yaml().load(text);
  }

  private static List<String> compare(String server) {
    return new ContractComparer(yaml(CONTRACT), yaml(server)).differences();
  }

  /** The same operations, written the way the server would. */
  private static final String SAME =
      CONTRACT.replace("'#/components/parameters/Id'", "'#/components/parameters/Id'");

  @Test
  @Tag("R17")
  void findsNothingWhenTheServerMatches() {
    assertThat(compare(SAME)).isEmpty();
  }

  @Test
  @Tag("R17")
  void findsAPathThatTheContractDoesNotHave() {
    assertThat(compare(SAME.replace("/api/things/{id}:", "/api/others/{id}:")))
        .anyMatch(d -> d.contains("/api/others/{id}") && d.contains("contract does not"));
  }

  @Test
  @Tag("R17")
  void findsAMethodThatTheContractDoesNotHave() {
    String server = SAME.replace("\n    post:", "\n    put:");
    assertThat(compare(server)).anyMatch(d -> d.startsWith("The server has PUT"));
  }

  @Test
  @Tag("R17")
  void findsAParameterThatDiffers() {
    String server = SAME.replace("name: page, in: query", "name: size, in: query");
    assertThat(compare(server)).anyMatch(d -> d.contains("parameters"));
    String moved = SAME.replace("name: page, in: query", "name: page, in: header");
    assertThat(compare(moved)).anyMatch(d -> d.contains("parameters"));
  }

  @Test
  @Tag("R17")
  void findsAStatusCodeThatDiffers() {
    assertThat(
            compare(SAME.replace("'201': { description: made }", "'200': { description: made }")))
        .anyMatch(d -> d.contains("answers with"));
  }

  @Test
  @Tag("R17")
  void findsAFieldThatIsRenamedOrChangesType() {
    assertThat(compare(SAME.replace("name: { type: string }", "title: { type: string }")))
        .anyMatch(d -> d.contains("fields"));
    assertThat(compare(SAME.replace("name: { type: string }", "name: { type: boolean }")))
        .anyMatch(d -> d.contains("fields"));
    assertThat(
            compare(
                SAME.replace(
                    "tags: { type: array, items: { type: string } }", "tags: { type: string }")))
        .anyMatch(d -> d.contains("fields"));
  }

  @Test
  @Tag("R17")
  void findsAnEnumValueThatDiffers() {
    assertThat(compare(SAME.replace("[PREPARER, APPROVER]", "[PREPARER, BOSS]")))
        .anyMatch(d -> d.contains("fields"));
  }

  @Test
  @Tag("R17")
  void findsADifferenceInTheRequestBody() {
    String thing = "schema: { $ref: '#/components/schemas/Thing' }";
    int request = SAME.lastIndexOf(thing);
    String server =
        SAME.substring(0, request)
            + "schema: { type: object, properties: { other: { type: string } } }"
            + SAME.substring(request + thing.length());
    assertThat(compare(server)).anyMatch(d -> d.contains("takes the fields"));
  }

  @Test
  @Tag("R17")
  void findsAnOperationOfTheContractThatTheServerLacks() {
    String server = SAME.replace("\n    post:", "\n    put:");

    assertThat(compare(server))
        .contains("The contract has POST /api/things/{id}, the server does not");
  }

  @Test
  @Tag("R17")
  void findsAPathOfTheContractThatTheServerLacks() {
    assertThat(compare("paths: {}\ncomponents: {}"))
        .contains(
            "The contract has GET /api/things/{id}, the server does not",
            "The contract has POST /api/things/{id}, the server does not");
  }

  @Test
  @Tag("R17")
  void readsAnyOfWithNullAsTheOtherAlternative() {
    Map<String, Object> document = yaml(CONTRACT);
    Map<String, Object> nullable =
        yaml("anyOf: [{ $ref: '#/components/schemas/Role' }, { type: 'null' }]");

    assertThat(ContractComparer.shape(document, nullable))
        .isEqualTo(ContractComparer.shape(document, yaml("$ref: '#/components/schemas/Role'")));
  }
}
