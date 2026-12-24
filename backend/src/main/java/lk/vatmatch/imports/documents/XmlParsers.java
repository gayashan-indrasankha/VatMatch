package lk.vatmatch.imports.documents;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.xml.sax.ErrorHandler;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

/**
 * The only place that makes an XML parser. The settings are those of "Reading XML safely" in
 * docs/security.md, and a test fails if another class creates a parser.
 */
final class XmlParsers {

  static final int MAX_DEPTH = 100;

  static {
    // A parser that cannot be made safe fails here, at the first upload, and no file is ever read
    // with an unsafe one.
    factory();
  }

  private XmlParsers() {}

  /** A new one for each file, because JAXP does not promise that a factory is thread-safe. */
  private static DocumentBuilderFactory factory() {
    try {
      // The JDK parser by name, so a library on the class path cannot replace it.
      var factory = DocumentBuilderFactory.newDefaultInstance();
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
      factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
      factory.setAttribute("jdk.xml.maxElementDepth", String.valueOf(MAX_DEPTH));
      factory.setXIncludeAware(false);
      factory.setExpandEntityReferences(false);
      factory.setNamespaceAware(true);
      return factory;
    } catch (ParserConfigurationException | IllegalArgumentException e) {
      // A parser that cannot be made safe must never be used, so the application does not start.
      throw new IllegalStateException("The XML parser cannot be made safe", e);
    }
  }

  /** Throws {@link SAXException} for anything that is broken or unsafe. */
  static Document parse(byte[] bytes) throws SAXException {
    try {
      DocumentBuilder builder = factory().newDocumentBuilder();
      // The default handler prints to the console, and the message may show file content.
      builder.setErrorHandler(
          new ErrorHandler() {
            @Override
            public void warning(SAXParseException e) {}

            @Override
            public void error(SAXParseException e) throws SAXException {
              throw e;
            }

            @Override
            public void fatalError(SAXParseException e) throws SAXException {
              throw e;
            }
          });
      return builder.parse(new ByteArrayInputStream(bytes));
    } catch (ParserConfigurationException e) {
      throw new IllegalStateException(e);
    } catch (IOException e) {
      // An in-memory stream cannot fail, so this is a reference to something outside.
      throw new SAXException("The file refers to something outside itself", e);
    }
  }
}
