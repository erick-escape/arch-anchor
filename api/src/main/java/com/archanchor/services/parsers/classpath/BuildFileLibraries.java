package com.archanchor.services.parsers.classpath;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The libraries a project's {@code pom.xml} or {@code build.gradle} declares and the ones
 * those depend on, in the versions the build gives them (#94). It knows no framework: a
 * library is found because the build leads to it.
 *
 * <pre>
 * List&lt;Path&gt; jars = new BuildFileLibraries(mavenRepositories).jarsOf(Path.of("uploads/shop"));
 * </pre>
 */
@Slf4j
@Component
public class BuildFileLibraries implements ProjectLibraries {

	private static final String POM = "pom.xml";

	private static final List<String> GRADLE_BUILDS = List.of("build.gradle", "build.gradle.kts");

	private final MavenRepositories repositories;

	private final EffectiveDependencies effectiveDependencies;

	public BuildFileLibraries(MavenRepositories repositories) {
		this.repositories = repositories;
		this.effectiveDependencies = new EffectiveDependencies(repositories);
	}

	@Override
	public List<Path> jarsOf(Path projectRoot) {
		Set<Path> jars = new LinkedHashSet<>();
		buildFilesOf(projectRoot).forEach(buildFile -> jars.addAll(jarsDeclaredBy(buildFile)));
		return List.copyOf(jars);
	}

	private static Stream<Path> buildFilesOf(Path projectRoot) {
		Stream<Path> pom = Stream.of(projectRoot.resolve(POM)).filter(Files::exists);
		Stream<Path> gradle = GRADLE_BUILDS.stream().map(projectRoot::resolve).filter(Files::exists).limit(1);
		return Stream.concat(pom, gradle);
	}

	private List<Path> jarsDeclaredBy(Path buildFile) {
		try {
			List<Path> jars = repositories.jarsOf(librariesOf(buildFile));
			log.info("Found {} libraries of {}", jars.size(), buildFile);
			return jars;
		}
		catch (IOException | RuntimeException e) {
			log.warn("Could not read the libraries of {}: {}", buildFile, e.getMessage(), e);
			return List.of();
		}
	}

	private DeclaredLibraries librariesOf(Path buildFile) throws IOException {
		return buildFile.endsWith(POM) ? effectiveDependencies.ofPom(buildFile)
				: effectiveDependencies.ofModel(GradleBuildFile.asPom(buildFile), buildFile);
	}

}
