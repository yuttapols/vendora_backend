package com.vendora.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

// Module rules from doc 05 §3.1 and plan VDR-119.
class ModuleBoundaryTest {

    static final List<String> MODULES = List.of(
            "auth",
            "company",
            "staff",
            "loyalty",
            "platform",
            "image",
            "catalog",
            "inventory",
            "ordering",
            "payment",
            "receipt",
            "report");

    // Allowed directions (design ITER3 §1 adds ordering and payment, ITER4 §1 adds report, ITER5 §1 adds receipt,
    // ITER6 §1 lets loyalty read company and staff, and ordering and payment call loyalty);
    // everything else is forbidden.
    static final Map<String, Set<String>> ALLOWED = Map.ofEntries(
            Map.entry("auth", Set.of("company", "staff", "loyalty")),
            Map.entry("platform", Set.of("company", "staff", "auth", "report")),
            Map.entry("company", Set.of("staff", "image")),
            Map.entry("image", Set.of()),
            Map.entry("staff", Set.of()),
            Map.entry("loyalty", Set.of("company", "staff")),
            Map.entry("catalog", Set.of("image")),
            Map.entry("inventory", Set.of("catalog")),
            Map.entry("ordering", Set.of("catalog", "inventory", "company", "loyalty")),
            Map.entry("payment", Set.of("ordering", "company", "image", "report", "receipt", "loyalty")),
            Map.entry("receipt", Set.of("ordering", "company", "staff")),
            Map.entry("report", Set.of()));

    static JavaClasses main;

    @BeforeAll
    static void importMain() {
        main = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.vendora");
    }

    @Test
    void common_dependsOnNoModule() {
        noClasses()
                .that()
                .resideInAPackage("com.vendora.common..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        MODULES.stream().map(m -> "com.vendora." + m + "..").toArray(String[]::new))
                .check(main);
    }

    @Test
    void entitiesAndRepositories_usedOnlyInsideTheirModule() {
        for (String module : MODULES) {
            classes()
                    .that()
                    .resideInAnyPackage(
                            "com.vendora." + module + ".entity..", "com.vendora." + module + ".repository..")
                    .should()
                    .onlyBeAccessed()
                    .byClassesThat()
                    .resideInAPackage("com.vendora." + module + "..")
                    .allowEmptyShould(true)
                    .check(main);
        }
    }

    @Test
    void controllers_doNotUseRepositories() {
        noClasses()
                .that()
                .areAnnotatedWith(RestController.class)
                .should()
                .dependOnClassesThat()
                .resideInAPackage("..repository..")
                .check(main);
    }

    @Test
    void everyEndpoint_hasPreAuthorize() {
        methods()
                .that()
                .arePublic()
                .and()
                .areDeclaredInClassesThat()
                .areAnnotatedWith(RestController.class)
                .and()
                .areNotStatic()
                .should()
                .beAnnotatedWith(PreAuthorize.class)
                .orShould()
                .beDeclaredInClassesThat()
                .areAnnotatedWith(PreAuthorize.class)
                .check(main);
    }

    @Test
    void time_comesFromClock() {
        noClasses()
                .should()
                .callMethod(java.time.Instant.class, "now")
                .orShould()
                .callMethod(java.time.LocalDateTime.class, "now")
                .orShould()
                .callMethod(java.time.LocalDate.class, "now")
                .check(main);
    }

    @Test
    void modules_dependOnlyInAllowedDirections() {
        for (String module : MODULES) {
            String[] forbidden = MODULES.stream()
                    .filter(other ->
                            !other.equals(module) && !ALLOWED.get(module).contains(other))
                    .map(other -> "com.vendora." + other + "..")
                    .toArray(String[]::new);
            noClasses()
                    .that()
                    .resideInAPackage("com.vendora." + module + "..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(forbidden)
                    .allowEmptyShould(true)
                    .check(main);
        }
    }
}
