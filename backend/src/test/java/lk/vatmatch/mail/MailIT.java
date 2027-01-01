package lk.vatmatch.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import lk.vatmatch.DatabaseTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.mail.health.MailHealthIndicator;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Mail leaves over real SMTP, to the mail catcher that compose.yaml also has (docs/design.md
 * "Accounts and sign-in"). The tests start their own.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"vatmatch.demo=false", "vatmatch.mail.from=vatmatch@vatmatch.example"})
@ExtendWith(OutputCaptureExtension.class)
@Tag("R23")
class MailIT extends DatabaseTestBase {

  private static final GenericContainer<?> MAILPIT =
      new GenericContainer<>("axllent/mailpit:v1.35.1")
          .withExposedPorts(1025, 8025)
          .waitingFor(Wait.forHttp("/api/v1/messages").forPort(8025));

  static {
    MAILPIT.start();
  }

  @DynamicPropertySource
  static void mailServer(DynamicPropertyRegistry registry) {
    registry.add("spring.mail.host", MAILPIT::getHost);
    registry.add("spring.mail.port", () -> MAILPIT.getMappedPort(1025));
  }

  private static final String MARKER = "address.marker@vatmatch.example";

  @Autowired Mail mail;
  @Autowired TransactionTemplate transaction;
  @Autowired ApplicationContext context;
  @Autowired JavaMailSenderImpl sender;
  @Autowired JsonMapper json;

  private final HttpClient client = HttpClient.newHttpClient();

  @BeforeEach
  void emptyTheMailbox() throws Exception {
    mailpit("DELETE", "/api/v1/messages");
  }

  @Test
  void sendsAPlainTextEmailOverSmtp() throws Exception {
    mail.send("person@vatmatch.example", "A made-up subject", "Your code is 123456. ආයුබෝවන්");

    await().atMost(Duration.ofSeconds(20)).until(() -> messages().size() == 1);
    JsonNode message =
        json.readTree(
            mailpit("GET", "/api/v1/message/" + messages().getFirst().get("ID").asString()));
    assertThat(message.path("From").path("Address").asString())
        .isEqualTo("vatmatch@vatmatch.example");
    assertThat(message.path("To").path(0).path("Address").asString())
        .isEqualTo("person@vatmatch.example");
    assertThat(message.path("Subject").asString()).isEqualTo("A made-up subject");
    assertThat(message.path("Text").asString().strip()).isEqualTo("Your code is 123456. ආයුබෝවන්");
  }

  /** The executor runs at once here, so what has left is known at every line. */
  @Test
  void sendsOnlyAfterTheTransactionWasCommittedAndNotAtAllAfterARollback() throws Exception {
    Mail atOnce = new Mail(sender, "vatmatch@vatmatch.example", Runnable::run);

    transaction.executeWithoutResult(status -> {
      atOnce.send("rolled.back@vatmatch.example", "Rolled back", "No.");
      status.setRollbackOnly();
    });
    assertThat(messages()).isEmpty();

    transaction.executeWithoutResult(status -> {
      atOnce.send("committed@vatmatch.example", "Committed", "Yes.");
      assertThat(messagesUnchecked()).as("nothing leaves before the commit").isEmpty();
    });

    assertThat(messages())
        .extracting(message -> message.path("Subject").asString())
        .containsExactly("Committed");
  }

  @Test
  void aServerThatIsNotThereLeavesALogLineWithoutTheAddress(CapturedOutput output)
      throws IOException {
    int closedPort;
    try (var socket = new ServerSocket(0)) {
      closedPort = socket.getLocalPort();
    }
    Mail nowhere = new Mail(senderTo(closedPort), "vatmatch@vatmatch.example", Runnable::run);

    nowhere.send(MARKER, "A subject", "A text");
    // The error of an address that cannot be read has the address in its message.
    nowhere.send("broken " + MARKER, "A subject", "A text");

    assertThat(output.getAll())
        .contains("An email could not be sent.")
        .contains("MailSendException")
        .doesNotContain(MARKER);
  }

  /**
   * The server takes the connection and says nothing. With the limits of application.properties the
   * sender gives up, and meanwhile the caller has already gone on.
   */
  @Test
  void givesUpOnAServerThatNeverAnswers(CapturedOutput output) throws IOException {
    try (var silent = new ServerSocket(0)) {
      var threads = new SimpleAsyncTaskExecutor("silent-");
      Mail waiting =
          new Mail(senderTo(silent.getLocalPort()), "vatmatch@vatmatch.example", threads);
      long before = System.nanoTime();

      waiting.send(MARKER, "A subject", "A text");

      assertThat(Duration.ofNanos(System.nanoTime() - before)).isLessThan(Duration.ofSeconds(2));
      await()
          .atMost(Duration.ofSeconds(30))
          .until(() -> output.getAll().contains("An email could not be sent."));
      assertThat(output.getAll()).doesNotContain(MARKER);
    }
  }

  @Test
  void stopsAndNamesTheSettingWhenTheSenderAddressIsMissing() {
    assertThatThrownBy(() -> new Mail(sender, "", Runnable::run))
        .hasMessage("The setting VATMATCH_MAIL_FROM is missing or is not an email address.");
    assertThatThrownBy(() -> new Mail(sender, "marker-without-at-sign", Runnable::run))
        .hasMessageContaining("VATMATCH_MAIL_FROM")
        .hasMessageNotContaining("marker-without-at-sign");
  }

  @Test
  void aCopyWithoutAMailServerSendsNothingAndSaysSo(CapturedOutput output) {
    new Mail(null, "", Runnable::run).send(MARKER, "A subject", "A text");

    assertThat(output.getAll())
        .contains("An email was not sent, because no mail server is set.")
        .doesNotContain(MARKER);
  }

  @Test
  @Tag("R19")
  void infoSaysThatThisCopyCanSendMail(@Value("${local.server.port}") int port) throws Exception {
    URI info = URI.create("http://localhost:" + port + "/api/info");
    HttpResponse<String> answer =
        client.send(HttpRequest.newBuilder(info).build(), HttpResponse.BodyHandlers.ofString());

    assertThat(json.readTree(answer.body()).path("mail").asBoolean()).isTrue();
  }

  @Test
  void theHealthCheckDoesNotAskTheMailServer() {
    assertThat(context.getBeansOfType(MailHealthIndicator.class)).isEmpty();
    assertThat(context.containsBean("mailHealthContributor")).isFalse();
  }

  /** The application's own sender, with its limits, pointed at a port of this computer. */
  private JavaMailSenderImpl senderTo(int port) {
    var other = new JavaMailSenderImpl();
    other.setJavaMailProperties(sender.getJavaMailProperties());
    other.setHost("localhost");
    other.setPort(port);
    return other;
  }

  private List<JsonNode> messages() throws Exception {
    List<JsonNode> found = new ArrayList<>();
    json.readTree(mailpit("GET", "/api/v1/messages")).path("messages").forEach(found::add);
    return found;
  }

  private List<JsonNode> messagesUnchecked() {
    try {
      return messages();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private String mailpit(String method, String path) throws Exception {
    URI address =
        URI.create("http://" + MAILPIT.getHost() + ":" + MAILPIT.getMappedPort(8025) + path);
    HttpResponse<String> answer =
        client.send(
            HttpRequest.newBuilder(address)
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(answer.statusCode()).isEqualTo(200);
    return answer.body();
  }
}
