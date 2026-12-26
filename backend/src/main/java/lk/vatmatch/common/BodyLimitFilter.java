package lk.vatmatch.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Every request body that is not an upload is at most 256 KB (T8). Jackson would otherwise read a
 * body of any size into memory before a rule such as {@code @Size} could look at it. The length
 * that a client states is checked first, and the bytes are counted as they arrive, so a chunked
 * body that states no length stops at the limit too.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class BodyLimitFilter extends OncePerRequestFilter {

  static final long LIMIT = 262_144;
  static final String SENTENCE = "The request is larger than 256 KB, so it was not read.";

  private final Problems problems;

  BodyLimitFilter(Problems problems) {
    this.problems = problems;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String type = request.getContentType();
    if (type != null && type.regionMatches(true, 0, "multipart/", 0, 10)) {
      chain.doFilter(request, response);
      return;
    }
    if (request.getContentLengthLong() > LIMIT) {
      problems.write(response, HttpStatus.CONTENT_TOO_LARGE, "TOO_LARGE", SENTENCE);
      return;
    }
    chain.doFilter(new Limited(request), response);
  }

  /** Thrown when more than the limit has arrived. The handler turns it into 413. */
  static final class BodyTooLarge extends IOException {
    BodyTooLarge() {
      super(SENTENCE);
    }
  }

  private static final class Limited extends HttpServletRequestWrapper {
    private ServletInputStream counting;

    Limited(HttpServletRequest request) {
      super(request);
    }

    @Override
    public ServletInputStream getInputStream() throws IOException {
      if (counting == null) {
        counting = new Counting(super.getInputStream());
      }
      return counting;
    }
  }

  private static final class Counting extends ServletInputStream {
    private final ServletInputStream in;
    private long total;

    Counting(ServletInputStream in) {
      this.in = in;
    }

    private void add(long n) throws IOException {
      if (n > 0 && (total += n) > LIMIT) {
        throw new BodyTooLarge();
      }
    }

    @Override
    public int read() throws IOException {
      int b = in.read();
      add(b < 0 ? 0 : 1);
      return b;
    }

    @Override
    public int read(byte[] buffer, int off, int len) throws IOException {
      int n = in.read(buffer, off, len);
      add(n);
      return n;
    }

    @Override
    public boolean isFinished() {
      return in.isFinished();
    }

    @Override
    public boolean isReady() {
      return in.isReady();
    }

    @Override
    public void setReadListener(ReadListener listener) {
      in.setReadListener(listener);
    }
  }
}
