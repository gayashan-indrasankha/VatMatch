package lk.vatmatch.imports;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import lk.vatmatch.DatabaseTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A real server and a real HTTP client, so the upload limit, the cookies and the multipart parser
 * work as they do for a browser. Each test starts with empty tables, because a test that rolls back
 * would not show whether a constraint was checked.
 */
public abstract class ImportTestBase extends DatabaseTestBase {

  public static final String HEADER =
      "record_ref,supplier_tin,supplier_name,invoice_number,invoice_date,net_amount,vat_amount\n";

  @LocalServerPort protected int port;
  @Autowired protected JdbcTemplate jdbc;
  @Autowired protected JsonMapper json;

  private final HttpClient client = HttpClient.newHttpClient();

  /** The status, the headers and the parsed body of an answer. */
  public record Answer(int status, HttpResponse<String> raw, JsonNode body) {
    public String code() {
      return body.path("code").asString();
    }
  }

  @BeforeEach
  void emptyTheTables() {
    jdbc.execute(
        "TRUNCATE approval_item, approval, record_change, match_candidate, match_result,"
            + " unrecorded_invoice, import_problem, purchase, credit_note, supplier_invoice,"
            + " file_import, supplier, audit_event");
    jdbc.update("UPDATE company SET current_run = 0");
  }

  protected Session signInAsPreparer() throws Exception {
    return signIn("preparer", PREPARER_PASSWORD);
  }

  protected Session signIn(String user, String password) throws Exception {
    HttpResponse<String> info = send("GET", "/api/info", null, null, null, null);
    String xsrf = cookie(info, "XSRF-TOKEN");
    HttpResponse<String> login =
        send(
            "POST",
            "/api/login",
            "XSRF-TOKEN=" + xsrf,
            xsrf,
            "application/json",
            "{\"username\":\"%s\",\"password\":\"%s\"}"
                .formatted(user, password)
                .getBytes(StandardCharsets.UTF_8));
    if (login.statusCode() != 200) {
      throw new AssertionError("Sign-in answered " + login.statusCode());
    }
    // The session cookie is Secure, so a client over http does not return it by itself.
    return new Session(
        "JSESSIONID=" + cookie(login, "JSESSIONID") + "; XSRF-TOKEN=" + cookie(login, "XSRF-TOKEN"),
        cookie(login, "XSRF-TOKEN"));
  }

  public record Session(String cookies, String token) {}

  /** Uploads a CSV file for a month, as a browser does. */
  protected Answer upload(Session session, String month, String csv, Integer confirmedRemovals)
      throws Exception {
    return upload(
        session, month, "purchases.csv", csv.getBytes(StandardCharsets.UTF_8), confirmedRemovals);
  }

  protected Answer upload(
      Session session, String month, String fileName, byte[] content, Integer confirmedRemovals)
      throws Exception {
    String query = confirmedRemovals == null ? "" : "?confirmedRemovals=" + confirmedRemovals;
    return post(session, "/api/months/" + month + "/purchases" + query, fileName, content);
  }

  /** Uploads one XML file or one zip of supplier documents, as a browser does. */
  protected Answer uploadDocuments(Session session, String fileName, byte[] content)
      throws Exception {
    return post(session, "/api/supplier-documents", fileName, content);
  }

  private Answer post(Session session, String path, String fileName, byte[] content)
      throws Exception {
    String boundary = "----vatmatch" + System.nanoTime();
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    body.write(
        ("--"
                + boundary
                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                + fileName
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n")
            .getBytes(StandardCharsets.UTF_8));
    body.write(content);
    body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
    HttpResponse<String> raw =
        send(
            "POST",
            path,
            session.cookies(),
            session.token(),
            "multipart/form-data; boundary=" + boundary,
            body.toByteArray());
    String text = raw.body();
    return new Answer(
        raw.statusCode(),
        raw,
        text == null || text.isBlank() ? json.createObjectNode() : json.readTree(text));
  }

  private HttpResponse<String> send(
      String method, String path, String cookies, String token, String type, byte[] body)
      throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .timeout(Duration.ofSeconds(60))
            .method(
                method,
                body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofByteArray(body));
    if (type != null) {
      request.header("Content-Type", type);
    }
    if (cookies != null) {
      request.header("Cookie", cookies);
    }
    if (token != null) {
      request.header("X-XSRF-TOKEN", token);
    }
    return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private static String cookie(HttpResponse<?> response, String name) {
    return response.headers().allValues("set-cookie").stream()
        .filter(h -> h.startsWith(name + "="))
        .map(h -> h.substring(name.length() + 1).split(";")[0])
        .reduce((first, second) -> second)
        .orElseThrow(() -> new AssertionError("No cookie " + name));
  }

  /** One of the made-up sample files in docs/samples, as text. */
  protected static String sample(String name) {
    try {
      return java.nio.file.Files.readString(java.nio.file.Path.of("..", "docs", "samples", name));
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  protected static byte[] sampleBytes(String name) {
    try {
      return java.nio.file.Files.readAllBytes(java.nio.file.Path.of("..", "docs", "samples", name));
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  /** A zip of files, in the order given. */
  protected static byte[] zip(java.util.Map<String, String> files) throws java.io.IOException {
    var bytes = new ByteArrayOutputStream();
    try (var out = new java.util.zip.ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
      for (var file : files.entrySet()) {
        out.putNextEntry(new java.util.zip.ZipEntry(file.getKey()));
        out.write(file.getValue().getBytes(StandardCharsets.UTF_8));
        out.closeEntry();
      }
    }
    return bytes.toByteArray();
  }

  // ---- made-up data, written straight to the tables ----

  /** One CSV line. The amounts are net and vat. */
  protected static String line(
      String ref, String tin, String name, String number, String date, String net, String vat) {
    return String.join(",", ref, tin, name, number, date, net, vat) + "\n";
  }

  /** Saves a supplier invoice as an earlier supplier upload would have. Returns its id. */
  protected long seedInvoice(
      String tin, String name, String number, String date, String net, String vat) {
    jdbc.update(
        "INSERT INTO supplier (tin, name) VALUES (?, ?) ON CONFLICT (tin) DO NOTHING", tin, name);
    long importId = supplierImport();
    return jdbc.queryForObject(
        "INSERT INTO supplier_invoice (id, supplier_tin, number, issue_date, net, vat, import_id)"
            + " VALUES (nextval('supplier_invoice_seq'), ?, ?, ?::date, ?::numeric, ?::numeric, ?)"
            + " RETURNING id",
        Long.class,
        tin,
        number,
        date,
        net,
        vat,
        importId);
  }

  protected void seedCreditNote(
      String tin, String number, String invoiceNumber, String net, String vat) {
    long importId = supplierImport();
    jdbc.update(
        "INSERT INTO credit_note (id, supplier_tin, number, invoice_number, issue_date, net, vat, import_id)"
            + " VALUES (nextval('credit_note_seq'), ?, ?, ?, '2026-10-20', ?::numeric, ?::numeric, ?)",
        tin,
        number,
        invoiceNumber,
        net,
        vat,
        importId);
  }

  private long supplierImport() {
    List<Long> found =
        jdbc.queryForList(
            "SELECT id FROM file_import WHERE kind = 'SUPPLIER_DOCUMENTS' LIMIT 1", Long.class);
    if (!found.isEmpty()) {
      return found.get(0);
    }
    return jdbc.queryForObject(
        "INSERT INTO file_import (id, kind, file_name, run_number, added, changed, removed, repeated,"
            + " rejected, imported_by) VALUES (nextval('file_import_seq'), 'SUPPLIER_DOCUMENTS',"
            + " 'seed.xml', 0, 0, 0, 0, 0, 0, (SELECT id FROM app_user WHERE username = 'preparer'))"
            + " RETURNING id",
        Long.class);
  }

  protected int run() {
    return jdbc.queryForObject("SELECT current_run FROM company", Integer.class);
  }

  protected long count(String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
  }
}
