package lk.vatmatch.imports.purchases;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Decodes UTF-8 and fails on bytes that are not UTF-8. Every character before the bad byte is
 * delivered first, so the caller knows exactly which line the bad byte is on. The reader that the
 * JDK offers can drop those characters.
 */
final class StrictUtf8Reader extends Reader {

  private final InputStream in;
  private final CharsetDecoder decoder =
      StandardCharsets.UTF_8
          .newDecoder()
          .onMalformedInput(CodingErrorAction.REPORT)
          .onUnmappableCharacter(CodingErrorAction.REPORT);
  private final ByteBuffer bytes = ByteBuffer.allocate(8_192);
  private final CharBuffer chars = CharBuffer.allocate(8_192).limit(0);
  private boolean eof;
  private CharacterCodingException pending;

  StrictUtf8Reader(InputStream in) {
    this.in = in;
  }

  @Override
  public int read(char[] target, int offset, int length) throws IOException {
    if (length == 0) {
      return 0;
    }
    while (!chars.hasRemaining()) {
      if (pending != null) {
        throw pending;
      }
      if (!fill()) {
        return -1;
      }
    }
    int n = Math.min(length, chars.remaining());
    chars.get(target, offset, n);
    return n;
  }

  /** Decodes more text. False at the end of the input. */
  private boolean fill() throws IOException {
    chars.clear();
    while (true) {
      if (!eof) {
        int read = in.read(bytes.array(), bytes.position(), bytes.remaining());
        if (read == -1) {
          eof = true;
        } else {
          bytes.position(bytes.position() + read);
        }
      }
      bytes.flip();
      CoderResult result = decoder.decode(bytes, chars, eof);
      bytes.compact();
      if (result.isError()) {
        try {
          result.throwException();
        } catch (CharacterCodingException e) {
          pending = e;
        }
      }
      if (chars.position() > 0 || pending != null) {
        chars.flip();
        return true;
      }
      if (eof) {
        chars.flip();
        return false;
      }
    }
  }

  @Override
  public void close() throws IOException {
    in.close();
  }
}
