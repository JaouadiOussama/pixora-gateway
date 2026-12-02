package io.github.jaouadioussama.pixora.gateway;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

class ArchitectureTest {

  private static final String ROOT = "io.github.jaouadioussama.pixora.gateway";

  private final JavaClasses classes =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages(ROOT);

  @Test
  void shouldNotUseFieldInjection() {
    // The scaffold has no injected classes yet; the rule applies as soon as there are some.
    NO_CLASSES_SHOULD_USE_FIELD_INJECTION.allowEmptyShould(true).check(classes);
  }

  @Test
  void shouldNotDependOnSpringWebMvc() {
    noClasses()
        .should()
        .dependOnClassesThat()
        .resideInAPackage("org.springframework.web.servlet..")
        .check(classes);
  }

  @Test
  void shouldMarkEveryPackageNullMarked() {
    Set<String> unmarked =
        classes.stream()
            .map(c -> c.getPackage())
            .filter(p -> !p.isAnnotatedWith(NullMarked.class))
            .map(p -> p.getName())
            .collect(Collectors.toSet());

    assertThat(unmarked).isEmpty();
  }
}
