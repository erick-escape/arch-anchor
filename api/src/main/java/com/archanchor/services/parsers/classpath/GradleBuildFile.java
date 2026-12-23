package com.archanchor.services.parsers.classpath;

import org.apache.maven.model.Dependency;
import org.apache.maven.model.DependencyManagement;
import org.apache.maven.model.Model;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the libraries a Gradle build lists, in Groovy or in Kotlin, as the pom that would
 * list the same: a platform is an imported BOM. The build is a program and is never run,
 * so only coordinates written in it as text are seen: not a version in a variable or a
 * version catalog, nor one a plugin supplies.
 *
 * <pre>
 * Model pom = GradleBuildFile.asPom(project.resolve("build.gradle"));
 * </pre>
 */
final class GradleBuildFile {

	private static final String COORDINATES = "['\"]([^'\"]+)['\"]";

	// implementation 'g:a:v', implementation("g:a:v"), implementation(platform("g:a:v")).
	private static final Pattern LIBRARY = Pattern.compile(
			"\\b(?:implementation|api|compileOnly|runtimeOnly)\\b\\s*\\(?\\s*(platform|enforcedPlatform)?\\s*\\(?\\s*"
					+ COORDINATES);

	// The dependency management plugin's way to import a BOM.
	private static final Pattern MAVEN_BOM = Pattern.compile("\\bmavenBom\\b\\s*\\(?\\s*" + COORDINATES);

	private GradleBuildFile() {
	}

	static Model asPom(Path buildFile) throws IOException {
		String build = Files.readString(buildFile);
		Model pom = emptyPom();
		Matcher library = LIBRARY.matcher(build);
		while (library.find()) {
			addTo(pom, library.group(2), library.group(1) != null);
		}
		Matcher bom = MAVEN_BOM.matcher(build);
		while (bom.find()) {
			addTo(pom, bom.group(1), true);
		}
		return pom;
	}

	private static Model emptyPom() {
		Model pom = new Model();
		pom.setModelVersion("4.0.0");
		pom.setGroupId("gradle");
		pom.setArtifactId("build");
		pom.setVersion("1");
		pom.setDependencyManagement(new DependencyManagement());
		return pom;
	}

	private static void addTo(Model pom, String coordinates, boolean platform) {
		String[] part = coordinates.split("@")[0].split(":");
		if (part.length < 2) {
			return;
		}
		Dependency library = new Dependency();
		library.setGroupId(part[0]);
		library.setArtifactId(part[1]);
		library.setVersion(part.length > 2 ? part[2] : null);
		library.setClassifier(part.length > 3 ? part[3] : null);
		if (!platform) {
			pom.addDependency(library);
			return;
		}
		library.setType("pom");
		library.setScope("import");
		pom.getDependencyManagement().addDependency(library);
	}

}
