package io.github.jaouadioussama.pixora.user;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import jakarta.persistence.Entity;
import org.springframework.data.repository.Repository;
import org.springframework.web.bind.annotation.RestController;

/**
 * The layout rules of conventions.md section 2. The rules allow an empty set of classes, because
 * the service starts without features; they gain teeth with the first one.
 */
@AnalyzeClasses(
    packagesOf = UserServiceApplication.class,
    importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

  private static final String ROOT_PACKAGE = UserServiceApplication.class.getPackageName();

  @ArchTest
  static final ArchRule featurePackagesHaveNoCycles =
      slices().matching(ROOT_PACKAGE + ".(*)..").should().beFreeOfCycles().allowEmptyShould(true);

  @ArchTest
  static final ArchRule controllersDoNotUseRepositories =
      noClasses()
          .that()
          .areAnnotatedWith(RestController.class)
          .should()
          .dependOnClassesThat()
          .areAssignableTo(Repository.class)
          .allowEmptyShould(true);

  @ArchTest
  static final ArchRule entitiesStayInTheirFeature =
      classes()
          .that()
          .areAnnotatedWith(Entity.class)
          .should(onlyBeUsedInTheirOwnPackage())
          .allowEmptyShould(true);

  @ArchTest
  static final ArchRule entitiesDoNotAppearInControllersOrRecords =
      noClasses()
          .that()
          .areAnnotatedWith(RestController.class)
          .or()
          .areRecords()
          .should()
          .dependOnClassesThat()
          .areAnnotatedWith(Entity.class)
          .allowEmptyShould(true);

  @ArchTest
  static final ArchRule onlyOutboxUsesKafka =
      noClasses()
          .that()
          .resideOutsideOfPackage(ROOT_PACKAGE + ".outbox..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("org.apache.kafka..", "org.springframework.kafka..")
          .allowEmptyShould(true);

  private static ArchCondition<JavaClass> onlyBeUsedInTheirOwnPackage() {
    return new ArchCondition<>("only be used in their own package") {
      @Override
      public void check(JavaClass entity, ConditionEvents events) {
        for (Dependency dependency : entity.getDirectDependenciesToSelf()) {
          JavaClass user = dependency.getOriginClass();
          if (!user.getPackageName().equals(entity.getPackageName())) {
            events.add(SimpleConditionEvent.violated(entity, dependency.getDescription()));
          }
        }
      }
    };
  }
}
