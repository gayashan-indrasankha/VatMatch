package lk.vatmatch.security;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The mail catcher that compose.yaml also has, started once for the tests of this package. */
final class Mailbox {

  private static final GenericContainer<?> MAILPIT =
      new GenericContainer<>("axllent/mailpit:v1.35.1")
          .withExposedPorts(1025, 8025)
          .waitingFor(Wait.forHttp("/api/v1/messages").forPort(8025));

  static {
    MAILPIT.start();
  }

  private static final HttpClient CLIENT = HttpClient.newHttpClient();
  private static final JsonMapper JSON = new JsonMapper();

  private Mailbox() {}

  static String host() {
    return MAILPIT.getHost();
  }

  static int port() {
    return MAILPIT.getMappedPort(1025);
  }

  static void empty() throws IOException, InterruptedException {
    call("DELETE", "/api/v1/messages");
  }

  /** Who got each email that arrived, newest first. */
  static List<String> recipients() throws IOException, InterruptedException {
    List<String> found = new ArrayList<>();
    for (JsonNode message : messages()) {
      found.add(message.path("To").path(0).path("Address").asString());
    }
    return found;
  }

  /** The text of the newest email. */
  static String newestText() throws IOException, InterruptedException {
    String id = messages().getFirst().path("ID").asString();
    return JSON.readTree(call("GET", "/api/v1/message/" + id)).path("Text").asString();
  }

  private static List<JsonNode> messages() throws IOException, InterruptedException {
    List<JsonNode> found = new ArrayList<>();
    JSON.readTree(call("GET", "/api/v1/messages")).path("messages").forEach(found::add);
    return found;
  }

  private static String call(String method, String path) throws IOException, InterruptedException {
    URI address =
        URI.create("http://" + MAILPIT.getHost() + ":" + MAILPIT.getMappedPort(8025) + path);
    return CLIENT
        .send(
            HttpRequest.newBuilder(address)
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build(),
            HttpResponse.BodyHandlers.ofString())
        .body();
  }
}
