package lk.vatmatch.imports.documents;

import javax.xml.parsers.DocumentBuilderFactory;

/** Makes an XML parser outside XmlParsers. A test must find it. */
class UnsafeParserMaker {

  Object make() {
    return DocumentBuilderFactory.newInstance();
  }
}
