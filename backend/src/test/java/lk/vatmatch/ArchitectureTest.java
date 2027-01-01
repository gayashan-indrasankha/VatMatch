package lk.vatmatch;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/** The table "Parts of the application" in docs/design.md, as a test. */
class ArchitectureTest {

  /** Package to the other packages of the application that it may use. "common" is added below. */
  static final Map<String, Set<String>> MAY_USE =
      Map.of(
          "matching", Set.of(),
          "imports", Set.of("runs", "history"),
          "runs", Set.of("matching"),
          "review", Set.of("history"),
          "approvals", Set.of("history"),
          "history", Set.of(),
          "security", Set.of("history", "mail"),
          "mail", Set.of(),
          "demo", Set.of("imports", "history"),
          "common", Set.of());

  /** Returns one sentence for each use of a package that the table does not allow. */
  static List<String> violations(JavaClasses classes, String root) {
    Set<String> found = new LinkedHashSet<>();
    for (JavaClass from : classes) {
      String fromPackage = partOf(from, root);
      if (fromPackage == null) {
        continue;
      }
      if (!MAY_USE.containsKey(fromPackage)) {
        found.add("Package " + fromPackage + " is not in the design: " + from.getName());
        continue;
      }
      for (JavaClass to :
          from.getDirectDependenciesFromSelf().stream().map(d -> d.getTargetClass()).toList()) {
        String toPackage = partOf(to, root);
        if (fromPackage.equals("matching") && toPackage == null && !onlyJdk(to)) {
          found.add("matching may only use the JDK, not " + to.getName() + ": " + from.getName());
          continue;
        }
        if (toPackage == null || toPackage.equals(fromPackage)) {
          continue;
        }
        boolean allowed =
            MAY_USE.get(fromPackage).contains(toPackage)
                || (toPackage.equals("common") && !fromPackage.equals("matching"));
        if (!allowed) {
          found.add(fromPackage + " may not use " + toPackage + ": " + from.getName());
        }
      }
    }
    return List.copyOf(found);
  }

  /** Primitives and arrays of them have no package. Everything else must come from the JDK. */
  private static boolean onlyJdk(JavaClass type) {
    JavaClass base = type.getBaseComponentType();
    return base.isPrimitive() || base.getPackageName().startsWith("java.");
  }

  /** The first package below the root, or null for a class outside the root. */
  private static String partOf(JavaClass type, String root) {
    String name = type.getPackageName();
    if (!name.startsWith(root + ".")) {
      return null;
    }
    String rest = name.substring(root.length() + 1);
    int dot = rest.indexOf('.');
    return dot < 0 ? rest : rest.substring(0, dot);
  }

  @Test
  void everyPackageOfTheApplicationUsesOnlyWhatTheDesignAllows() {
    JavaClasses classes =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("lk.vatmatch");

    assertThat(violations(classes, "lk.vatmatch")).isEmpty();
  }

  @Test
  void failsWhenMatchingUsesAnotherPackage() {
    JavaClasses fixture = new ClassFileImporter().importPackages("lk.vatmatch.testfixture");

    List<String> found = violations(fixture, "lk.vatmatch.testfixture");

    assertThat(found).anyMatch(line -> line.startsWith("matching may not use history"));
  }

  @Test
  void failsWhenMatchingUsesAFrameworkWithoutUsingAnotherPackage() {
    JavaClasses fixture = new ClassFileImporter().importPackages("lk.vatmatch.testfixture");

    assertThat(violations(fixture, "lk.vatmatch.testfixture"))
        .anyMatch(line ->
            line.startsWith("matching may only use the JDK")
                && line.contains("org.springframework")
                && line.contains("SpringMatcher"));
  }

  @Test
  void theTableCoversEveryPackageNamedInTheDesign() {
    assertThat(new TreeSet<>(MAY_USE.keySet()))
        .containsExactly(
            "approvals",
            "common",
            "demo",
            "history",
            "imports",
            "mail",
            "matching",
            "review",
            "runs",
            "security");
  }
}
