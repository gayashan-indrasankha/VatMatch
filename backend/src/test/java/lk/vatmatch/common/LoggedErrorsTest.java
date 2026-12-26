package lk.vatmatch.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("T19")
class LoggedErrorsTest {

  @Test
  void keepsTheClassNamesAndDropsTheMessagesOfTheWholeChain() {
    var inner = new IllegalStateException("Detail: Key (tin)=(123456789) already exists");
    var outer = new RuntimeException("outer 123456789", inner);

    Throwable copy = LoggedErrors.withoutMessages(outer);

    assertThat(copy.toString()).isEqualTo("java.lang.RuntimeException");
    assertThat(copy.getCause().toString()).isEqualTo("java.lang.IllegalStateException");
    assertThat(copy.getStackTrace()).isEqualTo(outer.getStackTrace());
  }

  @Test
  void stopsWhenTwoExceptionsAreEachOthersCause() {
    var first = new RuntimeException("first");
    var second = new RuntimeException("second");
    first.initCause(second);
    second.initCause(first);

    Throwable copy = LoggedErrors.withoutMessages(first);

    assertThat(copy.getCause()).isNotNull();
    assertThat(copy.getCause().getCause()).isNull();
  }
}
