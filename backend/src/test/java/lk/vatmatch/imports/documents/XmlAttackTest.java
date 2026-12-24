package lk.vatmatch.imports.documents;

import static lk.vatmatch.imports.documents.UblFiles.COMPANY_TIN;
import static lk.vatmatch.imports.documents.UblFiles.utf8;
import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** T1 to T4 of docs/security.md. Each attack is a file that a stranger could upload. */
@Tag("T1")
@Tag("T2")
@Tag("T3")
@Tag("T4")
class XmlAttackTest {

  private static final String SECRET = "TOP-SECRET-CONTENT-4711";

  private final SupplierDocumentReader reader = new SupplierDocumentReader();
  private HttpServer server;
  private final AtomicInteger requests = new AtomicInteger();

  @BeforeEach
  void startLocalWebServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/",
        exchange -> {
          requests.incrementAndGet();
          byte[] body = "<!ELEMENT x ANY>".getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(200, body.length);
          exchange.getResponseBody().write(body);
          exchange.close();
        });
    server.start();
  }

  @AfterEach
  void stopLocalWebServer() {
    server.stop(0);
  }

  private String address() {
    return "http://127.0.0.1:" + server.getAddress().getPort() + "/evil";
  }

  private DocumentUpload read(byte[] bytes) {
    return reader.read(new ByteArrayInputStream(bytes), "evil.xml", COMPANY_TIN);
  }

  /** The file is rejected alone, says nothing about its content, and made no request. */
  private void assertRefused(DocumentUpload upload) {
    assertThat(upload.documents()).isEmpty();
    assertThat(upload.problems())
        .singleElement()
        .satisfies(p -> {
          assertThat(p.problem()).contains("not XML, or it is not safe to read");
          assertThat(p.problem()).doesNotContain(SECRET);
        });
    assertThat(requests).hasValue(0);
  }

  private static String withDoctype(String doctype) {
    return UblFiles.invoice("INV-1")
        .replace("?>\n<Invoice", "?>\n" + doctype + "\n<Invoice")
        .replace("<cbc:ID>INV-1</cbc:ID>", "<cbc:ID>&e;</cbc:ID>");
  }

  @Test
  void refusesAFileThatReadsALocalFile(@TempDir Path dir) throws IOException {
    Path secret = Files.writeString(dir.resolve("secret.txt"), SECRET);
    String xml = withDoctype("<!DOCTYPE Invoice [<!ENTITY e SYSTEM \"" + secret.toUri() + "\">]>");

    assertRefused(read(utf8(xml)));
  }

  @Test
  void refusesAFileThatMakesTheServerCallAnotherAddress() {
    String xml = withDoctype("<!DOCTYPE Invoice [<!ENTITY e SYSTEM \"" + address() + "\">]>");

    assertRefused(read(utf8(xml)));
  }

  @Test
  void refusesAFileThatLoadsAnExternalDtd() {
    String xml = withDoctype("<!DOCTYPE Invoice SYSTEM \"" + address() + ".dtd\">");

    assertRefused(read(utf8(xml)));
  }

  @Test
  void refusesAFileThatLoadsAParameterEntityFromAnotherAddress() {
    String xml = withDoctype("<!DOCTYPE Invoice [<!ENTITY % p SYSTEM \"" + address() + "\"> %p;]>");

    assertRefused(read(utf8(xml)));
  }

  @Test
  void refusesAFileThatNamesASchemaToLoad() {
    String xml =
        UblFiles.invoice("INV-1")
            .replace(
                "<Invoice ",
                "<Invoice xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\""
                    + " xsi:schemaLocation=\"urn:x "
                    + address()
                    + ".xsd\" ");

    DocumentUpload upload = read(utf8(xml));

    // Nobody loads the schema, so this is an ordinary document, and no request was made.
    assertThat(upload.problems()).isEmpty();
    assertThat(upload.documents()).hasSize(1);
    assertThat(requests).hasValue(0);
  }

  @Test
  void doesNotIncludeAnotherFileThroughXInclude() {
    String xml =
        UblFiles.invoice("INV-1")
            .replace(
                "<cbc:UBLVersionID>",
                "<xi:include xmlns:xi=\"http://www.w3.org/2001/XInclude\" href=\""
                    + address()
                    + "\"/><cbc:UBLVersionID>");

    read(utf8(xml));

    assertThat(requests).hasValue(0);
  }

  @Test
  void refusesAnEntityBombBeforeAnythingExpands() {
    var bomb = new StringBuilder("<!DOCTYPE Invoice [<!ENTITY a0 \"lol\">");
    for (int i = 1; i <= 9; i++) {
      bomb.append("<!ENTITY a%d \"%s\">".formatted(i, ("&a" + (i - 1) + ";").repeat(10)));
    }
    bomb.append("]>");
    String xml = withDoctype(bomb.toString()).replace("&e;", "&a9;");

    long start = System.nanoTime();
    DocumentUpload upload = read(utf8(xml));

    assertRefused(upload);
    assertThat(System.nanoTime() - start).isLessThan(5_000_000_000L);
  }

  @Test
  void refusesAFileWithAnInternalEntityToo() {
    assertRefused(read(utf8(withDoctype("<!DOCTYPE Invoice [<!ENTITY e \"INV-9\">]>"))));
  }

  @Test
  void refusesTheSameAttacksInUtf16() {
    String xml =
        withDoctype("<!DOCTYPE Invoice [<!ENTITY e SYSTEM \"" + address() + "\">]>")
            .replace("encoding=\"UTF-8\"", "encoding=\"UTF-16\"");

    assertRefused(read(xml.getBytes(StandardCharsets.UTF_16)));
    assertRefused(read(xml.getBytes(StandardCharsets.UTF_16LE)));
  }

  @Test
  void refusesAFileThatIsNestedMoreThanOneHundredLevelsDeep() {
    String xml =
        UblFiles.invoice("INV-1")
            .replace(
                "<cbc:UBLVersionID>",
                "<a>".repeat(101) + "</a>".repeat(101) + "<cbc:UBLVersionID>");

    assertRefused(read(utf8(xml)));
  }

  @Test
  void refusesAFileThatIsNestedAThousandLevelsDeepWithoutRunningOutOfStack() {
    String xml = "<a>".repeat(140_000) + "</a>".repeat(140_000);

    assertRefused(read(utf8(xml)));
  }

  @Test
  void acceptsAFileThatIsNestedExactlyAtTheLimitOfTheParser() {
    // The invoice itself is 3 levels deep, so 90 more stay below 100 and must be read.
    String xml =
        UblFiles.invoice("INV-1")
            .replace(
                "<cbc:UBLVersionID>", "<a>".repeat(90) + "</a>".repeat(90) + "<cbc:UBLVersionID>");

    assertThat(read(utf8(xml)).documents()).hasSize(1);
  }

  @Test
  void rejectsAFileOfMoreThanOneMegabyteAndNothingElse() {
    String padding = "<!--" + "x".repeat(SupplierDocumentReader.MAX_FILE_BYTES) + "-->";
    String xml =
        UblFiles.invoice("INV-1").replace("<cbc:UBLVersionID>", padding + "<cbc:UBLVersionID>");

    DocumentUpload upload = read(utf8(xml));

    assertThat(upload.documents()).isEmpty();
    assertThat(upload.problems())
        .singleElement()
        .satisfies(p -> assertThat(p.problem()).contains("larger than 1 MB"));
  }

  @Test
  void readsAFileOfExactlyOneMegabyte() {
    String xml = UblFiles.invoice("INV-1");
    int pad = SupplierDocumentReader.MAX_FILE_BYTES - xml.length() - "<!---->".length();
    String exact =
        xml.replace("<cbc:UBLVersionID>", "<!--" + "x".repeat(pad) + "--><cbc:UBLVersionID>");
    assertThat(utf8(exact)).hasSize(SupplierDocumentReader.MAX_FILE_BYTES);

    assertThat(read(utf8(exact)).documents()).hasSize(1);
  }

  /** The rule "one class makes parsers" of docs/security.md, as a function so it can be tried. */
  static List<String> parserMakers(JavaClasses classes) {
    Set<String> parserTypes =
        Set.of(
            "javax.xml.parsers.DocumentBuilderFactory",
            "javax.xml.parsers.SAXParserFactory",
            "javax.xml.stream.XMLInputFactory",
            "javax.xml.transform.TransformerFactory",
            "javax.xml.validation.SchemaFactory",
            "org.xml.sax.helpers.XMLReaderFactory");
    return classes.stream()
        .filter(c ->
            c.getMethodCallsFromSelf().stream()
                .anyMatch(call -> parserTypes.contains(call.getTargetOwner().getName())))
        .map(JavaClass::getName)
        .sorted()
        .toList();
  }

  @Test
  void onlyXmlParsersMakesParsers() {
    JavaClasses classes =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("lk.vatmatch");

    assertThat(parserMakers(classes)).containsExactly("lk.vatmatch.imports.documents.XmlParsers");
  }

  @Test
  void theRuleFindsAClassThatMakesItsOwnParser() {
    JavaClasses fixture = new ClassFileImporter().importPackages("lk.vatmatch.testfixture.imports");

    assertThat(parserMakers(fixture))
        .containsExactly("lk.vatmatch.testfixture.imports.UnsafeParserMaker");
  }
}
