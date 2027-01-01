package com.bankledger;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModule;
import org.springframework.modulith.core.ApplicationModules;

/** Each package next to this class is a module. The test reads the compiled code and starts nothing. */
class ModuleTest {

    /** Which modules each module may use. Changing this table is a change to the design. */
    private static final Map<String, Set<String>> MAY_USE = Map.of(
            "platform", Set.of(),
            "audit", Set.of("platform"),
            "idempotency", Set.of("platform"),
            "posting", Set.of("platform"),
            "reconciliation", Set.of("platform"),
            "account", Set.of("audit", "platform"),
            "payment", Set.of("account", "posting", "idempotency", "audit", "platform"));

    private final ApplicationModules modules = ApplicationModules.of(BankLedgerApplication.class);

    @Test
    void everyModuleIsInTheTable() {
        assertThat(modules.stream().map(ModuleTest::name)).containsExactlyInAnyOrderElementsOf(MAY_USE.keySet());
    }

    @Test
    void modulesUseOnlyWhatTheTableAllows() {
        for (ApplicationModule module : modules) {
            Set<String> used = module.getDirectDependencies(modules).stream()
                    .map(dependency -> name(dependency.getTargetModule())).collect(Collectors.toSet());
            assertThat(MAY_USE.get(name(module))).as("what %s may use", name(module)).containsAll(used);
        }
    }

    /** Spring Modulith's own rules: no circles, and no use of a module's inner packages. */
    @Test
    void modulesHaveNoCirclesAndKeepTheirInnerPartsPrivate() {
        modules.verify();
    }

    private static String name(ApplicationModule module) {
        return module.getIdentifier().toString();
    }
}
