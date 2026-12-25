package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import lk.vatmatch.imports.ImportTestBase;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.JsonNode;

/**
 * T18: whatever goes wrong, the answer is one problem object with a code from docs/api.yaml and a
 * plain sentence, and it never shows SQL, a path, a class name or a stack trace. Each case below is
 * a way that a stranger could make the server fail, over real HTTP.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "vatmatch.demo=false")
@Tag("T18")
class ErrorFormatIT extends ImportTestBase {

  /** Things that only the inside of a server says. */
  private static final Pattern INSIDE =
      Pattern.compile(
          "(?i)(\\bselect\\b|\\binsert\\b|\\bupdate\\b.*\\bset\\b|\\bdelete from\\b|\\bwhere\\b"
              + "|sqlstate|psql|postgres|jdbc|hibernate|flyway|spring|tomcat|jackson|org\\.[a-z]"
              + "|java\\.|jakarta\\.|lk\\.vatmatch|\\.java|\\bat [a-z.]+\\(|caused by|exception"
              + "|stack ?trace|constraint|relation \"|column \"|[a-z]:\\\\|/(usr|home|app|tmp|var|etc)/"
              + "|\\.\\./)");

  /** Cases that Tomcat refuses by itself, before the filter chain or the firewall. */
  private static final List<String> BEFORE_SPRING =
      List.of("sample name with dots", "path with a backslash");

  /** The codes that docs/api.yaml allows. */
  private static final List<String> CODES = codes();

  @SuppressWarnings("unchecked")
  private static List<String> codes() {
    Map<String, Object> contract;
    try {
      contract = new Yaml().load(Files.readString(Path.of("..", "docs", "api.yaml")));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    Map<String, Object> schemas =
        (Map<String, Object>) ((Map<String, Object>) contract.get("components")).get("schemas");
    Map<String, Object> problem = (Map<String, Object>) schemas.get("Problem");
    Map<String, Object> properties = (Map<String, Object>) problem.get("properties");
    return (List<String>) ((Map<String, Object>) properties.get("code")).get("enum");
  }

  private HttpResponse<String> call(
      Http.Who who, String method, String path, String type, byte[] body) throws Exception {
    return new Http(port)
        .send(
            method,
            path,
            who == null ? null : who.cookies(),
            who == null ? null : who.token(),
            type,
            body);
  }

  private HttpResponse<String> json(Http.Who who, String method, String path, String body)
      throws Exception {
    return call(who, method, path, "application/json", body.getBytes(StandardCharsets.UTF_8));
  }

  private static byte[] multipart(String name, String fileName, byte[] content, String boundary) {
    var out = new java.io.ByteArrayOutputStream();
    out.writeBytes(
        ("--%s\r\nContent-Disposition: form-data; name=\"%s\"; filename=\"%s\"\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n")
            .formatted(boundary, name, fileName)
            .getBytes(StandardCharsets.UTF_8));
    out.writeBytes(content);
    out.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
    return out.toByteArray();
  }

  private HttpResponse<String> upload(
      Http.Who who, String path, String partName, String fileName, byte[] content)
      throws Exception {
    String boundary = "----attack" + System.nanoTime();
    return call(
        who,
        "POST",
        path,
        "multipart/form-data; boundary=" + boundary,
        multipart(partName, fileName, content, boundary));
  }

  @Test
  void everyFailureIsOneProblemWithACodeAndNothingFromTheInside() throws Exception {
    Http http = new Http(port);
    Http.Who preparer = http.signIn("preparer", PREPARER_PASSWORD);
    Http.Who approver = http.signIn("approver", APPROVER_PASSWORD);
    Map<String, HttpResponse<String>> answers = new LinkedHashMap<>();

    // Nobody, wrong role, nothing allows it
    answers.put("not signed in", call(null, "GET", "/api/me", null, null));
    answers.put("wrong role", json(preparer, "POST", "/api/approvals", "{}"));
    answers.put("closed address", json(preparer, "GET", "/api/anything", "{}"));
    answers.put("closed actuator", call(approver, "GET", "/actuator/env", null, null));
    answers.put("no token", json(preparer, "POST", "/api/records/1/notes", "{}"));
    // Things that do not exist, or are written wrongly
    answers.put("no such record", call(preparer, "GET", "/api/records/987654321", null, null));
    answers.put("record id not a number", call(preparer, "GET", "/api/records/abc", null, null));
    answers.put(
        "record id too large",
        call(preparer, "GET", "/api/records/99999999999999999999999", null, null));
    answers.put("negative record id", call(preparer, "GET", "/api/records/-5", null, null));
    answers.put("month not a month", call(preparer, "GET", "/api/months/xx/overview", null, null));
    answers.put("month 13", call(preparer, "GET", "/api/months/2026-13/records", null, null));
    answers.put(
        "page not a number",
        call(preparer, "GET", "/api/months/2026-10/records?page=abc", null, null));
    answers.put(
        "page far too large",
        call(preparer, "GET", "/api/months/2026-10/records?page=99999999999999999999", null, null));
    answers.put(
        "page size negative",
        call(preparer, "GET", "/api/months/2026-10/records?size=-1", null, null));
    answers.put(
        "sort that is not allowed",
        call(
            preparer,
            "GET",
            "/api/months/2026-10/records?sort=id;DROP%20TABLE%20purchase",
            null,
            null));
    answers.put(
        "state that does not exist",
        call(preparer, "GET", "/api/months/2026-10/records?result=%27%20OR%201=1", null, null));
    answers.put(
        "bad history filter",
        call(preparer, "GET", "/api/history?from=yesterday&to=%00", null, null));
    answers.put(
        "sample name with dots",
        call(preparer, "GET", "/api/demo/samples/..%2f..%2fx", null, null));
    // Bodies that are broken
    answers.put("login with no body", json(null, "POST", "/api/login", ""));
    answers.put(
        "login with broken json",
        call(
            new Http.Who("XSRF-TOKEN=" + http.anonymousToken(), null),
            "POST",
            "/api/login",
            "application/json",
            "{\"username\":".getBytes(StandardCharsets.UTF_8)));
    String xsrf = http.anonymousToken();
    Http.Who anonymousWithToken = new Http.Who("XSRF-TOKEN=" + xsrf, xsrf);
    answers.put(
        "login with broken json and token",
        json(anonymousWithToken, "POST", "/api/login", "{\"username\":"));
    answers.put("login with an array", json(anonymousWithToken, "POST", "/api/login", "[1,2]"));
    answers.put(
        "login with numbers",
        json(anonymousWithToken, "POST", "/api/login", "{\"username\":1,\"password\":[]}"));
    answers.put(
        "login with deep nesting",
        json(anonymousWithToken, "POST", "/api/login", "[".repeat(5000) + "]".repeat(5000)));
    answers.put(
        "login with the wrong type of content",
        call(
            anonymousWithToken,
            "POST",
            "/api/login",
            "text/plain",
            "username=a".getBytes(StandardCharsets.UTF_8)));
    answers.put(
        "approval with text for the run",
        json(approver, "POST", "/api/approvals", "{\"viewedRun\":\"x\",\"recordIds\":[1]}"));
    answers.put("approval with no body", json(approver, "POST", "/api/approvals", ""));
    answers.put(
        "approval with an empty list",
        json(approver, "POST", "/api/approvals", "{\"viewedRun\":1,\"recordIds\":[]}"));
    answers.put(
        "approval with ids that are strings",
        json(approver, "POST", "/api/approvals", "{\"viewedRun\":1,\"recordIds\":[\"a\"]}"));
    answers.put(
        "approval with a record that does not exist",
        json(approver, "POST", "/api/approvals", "{\"viewedRun\":1,\"recordIds\":[987654321]}"));
    answers.put(
        "note with an unknown decision",
        json(preparer, "POST", "/api/records/1/notes", "{\"decision\":\"MAYBE\"}"));
    answers.put(
        "note on a record that does not exist",
        json(
            preparer,
            "POST",
            "/api/records/987654321/notes",
            "{\"decision\":\"ACCEPTED\",\"note\":\"x\"}"));
    answers.put(
        "note that is too long",
        json(
            preparer,
            "POST",
            "/api/records/1/notes",
            "{\"decision\":\"ACCEPTED\",\"note\":\"" + "x".repeat(100_000) + "\"}"));
    // Files that are broken
    answers.put(
        "purchases as json",
        json(preparer, "POST", "/api/months/2026-10/purchases", "{\"file\":\"x\"}"));
    answers.put(
        "purchases without the file part",
        upload(preparer, "/api/months/2026-10/purchases", "other", "a.csv", new byte[] {'a'}));
    answers.put(
        "purchases with an empty file",
        upload(preparer, "/api/months/2026-10/purchases", "file", "a.csv", new byte[0]));
    answers.put(
        "purchases with binary content",
        upload(
            preparer,
            "/api/months/2026-10/purchases",
            "file",
            "a.csv",
            new byte[] {0, 1, 2, (byte) 0xff, (byte) 0xfe, 0, 0, 13, 10}));
    answers.put(
        "purchases for a month that is not one",
        upload(
            preparer,
            "/api/months/sql/purchases",
            "file",
            "a.csv",
            HEADER.getBytes(StandardCharsets.UTF_8)));
    answers.put(
        "purchases with a path as the name",
        upload(
            preparer,
            "/api/months/2026-10/purchases",
            "file",
            "../../etc/passwd",
            "x".getBytes(StandardCharsets.UTF_8)));
    answers.put(
        "purchases with SQL in the cells",
        upload(
            preparer,
            "/api/months/2026-10/purchases",
            "file",
            "a.csv",
            (HEADER + "x');DROP TABLE purchase;--,1,n,i,2026-10-01,1.00,0.18\n")
                .getBytes(StandardCharsets.UTF_8)));
    answers.put(
        "purchases with a confirmation that is text",
        upload(
            preparer,
            "/api/months/2026-10/purchases?confirmedRemovals=abc",
            "file",
            "a.csv",
            HEADER.getBytes(StandardCharsets.UTF_8)));
    answers.put(
        "documents that are not xml or a zip",
        upload(
            preparer,
            "/api/supplier-documents",
            "file",
            "a.zip",
            "not a zip".getBytes(StandardCharsets.UTF_8)));
    answers.put(
        "documents with a doctype",
        upload(
            preparer,
            "/api/supplier-documents",
            "file",
            "a.xml",
            "<!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><x>&e;</x>"
                .getBytes(StandardCharsets.UTF_8)));
    answers.put(
        "documents with no file part",
        upload(preparer, "/api/supplier-documents", "x", "a.xml", new byte[] {'<'}));
    // Too large: the container refuses it after Spring is done
    answers.put(
        "upload over 20 MB",
        upload(
            preparer,
            "/api/months/2026-10/purchases",
            "file",
            "big.csv",
            new byte[20 * 1024 * 1024 + 1024]));
    // Paths that the firewall refuses
    answers.put("path with a parameter", call(null, "GET", "/api/me;x=1", null, null));
    answers.put("path with dots", call(null, "GET", "/api/%2e%2e/api/me", null, null));
    answers.put("path with a double slash", call(null, "GET", "//api/me", null, null));
    answers.put("path with a backslash", call(null, "GET", "/api/me%5c..", null, null));

    List<String> problems = new ArrayList<>();
    for (var entry : answers.entrySet()) {
      HttpResponse<String> answer = entry.getValue();
      String what = entry.getKey() + " (" + answer.statusCode() + ")";
      if (answer.statusCode() < 400) {
        continue;
      }
      String type = answer.headers().firstValue("Content-Type").orElse("");
      if (BEFORE_SPRING.contains(entry.getKey())) {
        // The container refuses these before Spring runs, with a page of its own. It cannot be a
        // problem, but it may not say anything about the inside either.
        var seen = INSIDE.matcher(answer.body());
        if (seen.find()) {
          problems.add(what + " shows '" + seen.group() + "': " + answer.body());
        }
        continue;
      }
      if (!type.startsWith("application/problem+json")) {
        problems.add(what + " is not a problem, its type is " + type);
        continue;
      }
      JsonNode body = json.readTree(answer.body());
      if (!CODES.contains(body.path("code").asString())) {
        problems.add(what + " has the code " + body.path("code").asString());
      }
      if (body.path("status").asInt() != answer.statusCode()) {
        problems.add(what + " says status " + body.path("status"));
      }
      var found = INSIDE.matcher(answer.body());
      if (found.find()) {
        problems.add(what + " shows '" + found.group() + "': " + answer.body());
      }
    }

    assertThat(problems).isEmpty();
    assertThat(answers.values())
        .extracting(HttpResponse::statusCode)
        .as("the cases really cause errors")
        .contains(400, 401, 403, 404, 413, 415);
  }

  /** docs/api.yaml: the web server answers exactly 400, with a page of its own, before Spring. */
  @Test
  void answersExactly400ToAnEncodedSlashOrBackslashInAnApiPath() throws Exception {
    Http http = new Http(port);
    Http.Who preparer = http.signIn("preparer", PREPARER_PASSWORD);
    List<String> paths =
        List.of(
            "/api/demo/samples/..%2fpom.xml",
            "/api/demo/samples/a%2Fb",
            "/api/months/2026-10%2foverview",
            "/api/records/1%2F",
            "/api/me%5c..",
            "/api/records/1%5C2",
            "/api/months/2026-10%5Coverview");
    for (String path : paths) {
      assertThat(call(preparer, "GET", path, null, null).statusCode()).as(path).isEqualTo(400);
      assertThat(call(null, "GET", path, null, null).statusCode())
          .as("no user " + path)
          .isEqualTo(400);
    }
  }

  /** docs/api.yaml: an Accept header that rules out CSV gets 406 INVALID_REQUEST, as a problem. */
  @Test
  void answers406WithInvalidRequestWhenAcceptRulesOutTheCsvDownload() throws Exception {
    Http http = new Http(port);
    Http.Who preparer = http.signIn("preparer", PREPARER_PASSWORD);
    for (String accept : List.of("application/json", "application/xml", "image/png")) {
      var request =
          java.net.http.HttpRequest.newBuilder(
                  java.net.URI.create(
                      "http://localhost:" + port + "/api/months/2026-10/supplier-list.csv"))
              .header("Cookie", preparer.cookies())
              .header("Accept", accept)
              .GET()
              .build();
      var answer =
          java.net.http.HttpClient.newHttpClient()
              .send(request, java.net.http.HttpResponse.BodyHandlers.ofString());

      assertThat(answer.statusCode()).as(accept).isEqualTo(406);
      assertThat(answer.headers().firstValue("Content-Type").orElse(""))
          .as(accept)
          .startsWith("application/problem+json");
      JsonNode body = json.readTree(answer.body());
      assertThat(body.path("code").asString()).as(accept).isEqualTo("INVALID_REQUEST");
      assertThat(body.path("status").asInt()).as(accept).isEqualTo(406);
    }
  }

  @Test
  void theCheckForTheInsideFindsSqlAPathAndAStackTrace() {
    for (String bad :
        List.of(
            "ERROR: duplicate key value violates unique constraint \"purchase_pkey\"",
            "select * from purchase where id = 1",
            "at lk.vatmatch.review.ListController.list(ListController.java:55)",
            "C:\\Users\\x\\file.csv",
            "/home/app/uploads/a.csv",
            "org.postgresql.util.PSQLException")) {
      assertThat(INSIDE.matcher(bad).find()).as(bad).isTrue();
    }
    assertThat(
            INSIDE.matcher("The request is not valid. Check what you sent and try again.").find())
        .isFalse();
  }
}
