package lk.vatmatch.matching;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("R6")
class KeyTableTest {

  @Test
  void givesTheRanksUnderAKeyInOrderAndNothingForAnotherKey() {
    KeyTable table = new KeyTable();
    table.add("a", 7);
    table.add("b", 1);
    table.add("a", 3);
    table.add("a", 3);
    table.seal();

    assertThat(table.count("a")).isEqualTo(2);
    assertThat(table.rank("a", 0)).isEqualTo(3);
    assertThat(table.rank("a", 1)).isEqualTo(7);
    assertThat(table.count("b")).isEqualTo(1);
    assertThat(table.count("c")).isZero();
    assertThat(table.size()).isEqualTo(3);
  }

  @Test
  void keepsEveryKeyApartWhateverItsHash() {
    // Many keys, so that some hashes are very small and some very large (negative as an int).
    KeyTable table = new KeyTable();
    List<String> keys = new ArrayList<>();
    for (int i = 0; i < 20000; i++) {
      keys.add("key" + i);
      table.add("key" + i, i);
    }
    table.seal();

    for (int i = 0; i < keys.size(); i++) {
      int rank = i;
      assertThat(table.count(keys.get(i))).isGreaterThanOrEqualTo(1);
      boolean found = false;
      for (int place = 0; place < table.count(keys.get(i)); place++) {
        found |= table.rank(keys.get(i), place) == rank;
      }
      assertThat(found).as(keys.get(i)).isTrue();
    }
  }
}
