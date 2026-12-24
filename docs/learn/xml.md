# Reading files from strangers: XML and zip

## The problem

A supplier document is a file that somebody else wrote. A bad one can tell the parser "put the content of this file on your disk here", "call this web address", or "write this word a billion times". A zip file can be 100 KB and unpack to 10 GB. The shop owner who uploads a zip from a supplier never sees any of this, but the server must survive it.

## The idea

```text
bytes -> count size while reading -> zip or XML? (first bytes) -> parser with safe settings
      -> follow the contract path by path -> one SupplierDocument, or one reason
```

| Danger | Answer | Where it is decided |
|---|---|---|
| DOCTYPE, entities, external DTD (T1, T2, T3) | The parser refuses any DOCTYPE, and external access is off | `XmlParsers` |
| Very deep XML (T4) | At most 100 levels, and 1 MB for each file | `XmlParsers`, `SupplierDocumentReader` |
| Zip bomb, inner zip, too many files (T6) | Counted while reading, never trusted from the zip header | `SupplierDocumentReader` |
| File names such as `../x.xml` (T7) | A name is only text that is shown. Nothing touches the disk | the whole package |

One bad file rejects only that file. A damaged zip or a limit of the whole upload refuses everything, as in the table of the design.

## Walk through the code

1. `SupplierDocumentReader.java:46` reads the upload through a counting stream. It stops at 20 MB, whatever the zip says about itself.
2. `SupplierDocumentReader.java:48` looks at the first four bytes. A zip is a zip because of `PK`, not because of its name.
3. `SupplierDocumentReader.java:72` and `:79` count the files and the unzipped bytes while reading, folders included, because unpacking a folder costs the same. `readEntry` (line 118) keeps at most 1 MB of an entry, and counts the rest, so a 200 MB entry is noticed but never held in memory. Line 93 compares the entries that were read with the number that the end of the zip declares. `ZipInputStream` stops without complaint at bytes that are not an entry, so a cut zip would otherwise lose files silently.
4. `XmlParsers.java:34` and `:38` are the two settings that matter most: no DOCTYPE at all, and a depth limit. It is the only class that makes a parser, a new one for each file, from `newDefaultInstance()` so that a library on the class path cannot replace the JDK parser.
5. `DocumentContract.java:117` finds a field by walking one child at a time. `ID` is also inside the invoice lines, so searching for the name would find the wrong one.
6. `SupplierDocumentReader.java:192` compares files of one upload, so two files that disagree are both rejected whatever their order in the zip.

## What could go wrong

A beginner turns on `FEATURE_SECURE_PROCESSING` and thinks it is done. It limits some things, but it does not refuse a DOCTYPE. Another mistake is to trust `entry.getSize()` from the zip, which the file's author wrote. `XmlAttackTest` has the attacks with a local web server that must receive no request, and `ZipAttackTest` has a 100 KB zip that unpacks to 101 MB. `noClassOfImportsUsesTheFileSystem` fails if any class in `imports` uses `Files`, `Path` or `File`, which is how "nothing is written under an uploaded name" is enforced. A third mistake is to make a second parser somewhere else with the default settings. `onlyXmlParsersMakesParsers` fails then.

## What was not chosen

- StAX (`XMLInputFactory`) reads a file with a DOCTYPE without complaint, as the security document says.
- `ZipFile` reads the list at the end of the file, which the author controls. It is fine for files we trust and not here.
- Checking the whole UBL schema would be the better choice if VatMatch had to prove that a document is valid UBL. It only needs ten fields, so tests use the schema and the program does not.

## Five questions

1. What is an XXE attack? A DOCTYPE defines an entity that points to a file or an address, and the parser puts it into the document, so the attacker sees a local file or the server calls a web address.
2. Why refuse the DOCTYPE and not only the external access? Then entity bombs cannot expand either, and no setting has to be remembered one by one.
3. What if a zip says each file is 10 bytes? We do not read the size from the zip. We count what comes out of the stream.
4. What if the zip contains a zip? The inner one is rejected as a file and never opened, so nesting cannot multiply the size.
5. What if two files in a zip contradict each other? Both are rejected, because choosing one would depend on the order.

## Try it yourself

In `XmlParsers.java`, delete the line with `disallow-doctype-decl`. Run `./mvnw test -Dtest=XmlAttackTest`. Five tests fail, among them `refusesAFileThatReadsALocalFile`. Undo with `git restore backend/src/main/java/lk/vatmatch/imports/documents/XmlParsers.java`.
