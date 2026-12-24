package lk.vatmatch.testfixture.imports;

import javax.xml.parsers.DocumentBuilderFactory;

/** Makes an XML parser outside XmlParsers. A test must find it. */
public class UnsafeParserMaker {

  public Object make() {
    return DocumentBuilderFactory.newInstance();
  }
}
