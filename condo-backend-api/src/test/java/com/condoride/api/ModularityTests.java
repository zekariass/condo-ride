package com.condoride.api;

import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.junit.jupiter.api.Test;

import org.springframework.modulith.core.ApplicationModules;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/** Module boundaries (technical design §6): verified on every build. */
class ModularityTests {

	static final ApplicationModules MODULES = ApplicationModules.of(CondoBackendApiApplication.class);

	static final JavaClasses CLASSES = new ClassFileImporter()
		.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
		.importPackages("com.condoride");

	private static final Pattern MODULE = Pattern.compile("^com\\.condoride\\.api\\.([a-z]+)\\..*");

	private static final Pattern SCHEMA = Pattern.compile("^com\\.condoride\\.jooq\\.([a-z]+)\\..*");

	@Test
	void modulesOnlyUseEachOthersPublicApplicationServicesAndEvents() {
		MODULES.verify();
	}

	/** Each module reads and writes only its own schema; other data comes through application services or events. */
	@Test
	void modulesOnlyTouchTheirOwnSchema() {
		classes().that()
			.resideInAPackage("com.condoride.api..")
			.should(onlyAccessOwnSchema())
			.because("one PostgreSQL schema per module; cross-module data goes through application services")
			.check(CLASSES);
	}

	@Test
	void noJpa() {
		noClasses().should()
			.dependOnClassesThat()
			.resideInAnyPackage("jakarta.persistence..", "org.hibernate..")
			.because("data access is jOOQ only (technical design §4)")
			.check(CLASSES);
	}

	private static ArchCondition<JavaClass> onlyAccessOwnSchema() {
		return new ArchCondition<>("only access the jOOQ classes of its own schema") {
			@Override
			public void check(JavaClass item, ConditionEvents events) {
				Matcher module = MODULE.matcher(item.getName());
				if (!module.matches()) {
					return;
				}
				String own = module.group(1);
				Set<Dependency> dependencies = item.getDirectDependenciesFromSelf();
				for (Dependency dependency : dependencies) {
					Matcher schema = SCHEMA.matcher(dependency.getTargetClass().getName());
					if (schema.matches() && !schema.group(1).equals(own)) {
						events.add(SimpleConditionEvent.violated(item,
								item.getName() + " (module " + own + ") uses schema " + schema.group(1) + ": "
										+ dependency.getDescription()));
					}
				}
			}
		};
	}

}
