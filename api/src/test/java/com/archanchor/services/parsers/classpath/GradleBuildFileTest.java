package com.archanchor.services.parsers.classpath;

import org.apache.maven.model.Dependency;
import org.apache.maven.model.Model;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** What is read of a Gradle build, which is never run (#94). */
class GradleBuildFileTest {

	@TempDir
	Path project;

	@ParameterizedTest
	@ValueSource(strings = { "implementation 'org.acme:orm:1.0'", "implementation \"org.acme:orm:1.0\"",
			"implementation('org.acme:orm:1.0')", "implementation(\"org.acme:orm:1.0\") { transitive = false }",
			"api 'org.acme:orm:1.0'", "compileOnly 'org.acme:orm:1.0'", "runtimeOnly 'org.acme:orm:1.0'",
			"implementation 'org.acme:orm:1.0@jar'" })
	void aLibraryIsReadInEveryWayItIsWritten(String declaration) throws IOException {
		assertThat(librariesOf(declaration)).containsExactly("org.acme:orm:1.0");
	}

	@ParameterizedTest
	@ValueSource(strings = { "testImplementation 'org.acme:junit:1.0'", "implementation project(':core')",
			"implementation files('libs/orm.jar')", "implementation libs.orm", "apiVersion = 'v1:2:3'" })
	void whatIsNotALibraryOfTheProductionCodeIsLeftOut(String declaration) throws IOException {
		assertThat(librariesOf(declaration)).isEmpty();
	}

	@Test
	void aLibraryMayLeaveItsVersionToAPlatform() throws IOException {
		assertThat(librariesOf("implementation 'org.acme:orm'")).containsExactly("org.acme:orm:null");
	}

	@ParameterizedTest
	@ValueSource(strings = { "implementation platform('org.acme:bom:1.0')",
			"implementation(platform(\"org.acme:bom:1.0\"))", "api enforcedPlatform('org.acme:bom:1.0')",
			"dependencyManagement { imports { mavenBom 'org.acme:bom:1.0' } }",
			"dependencyManagement { imports { mavenBom(\"org.acme:bom:1.0\") } }" })
	void aPlatformIsAnImportedBom(String declaration) throws IOException {
		Model pom = pomOf(declaration);

		assertThat(pom.getDependencies()).isEmpty();
		assertThat(pom.getDependencyManagement().getDependencies()).singleElement().satisfies(bom -> {
			assertThat(coordinatesOf(bom)).isEqualTo("org.acme:bom:1.0");
			assertThat(bom.getType()).isEqualTo("pom");
			assertThat(bom.getScope()).isEqualTo("import");
		});
	}

	private List<String> librariesOf(String build) throws IOException {
		return pomOf(build).getDependencies().stream().map(GradleBuildFileTest::coordinatesOf).toList();
	}

	private Model pomOf(String build) throws IOException {
		return GradleBuildFile.asPom(Files.writeString(project.resolve("build.gradle"), build));
	}

	private static String coordinatesOf(Dependency library) {
		return library.getGroupId() + ":" + library.getArtifactId() + ":" + library.getVersion();
	}

}
