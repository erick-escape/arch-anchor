package com.archanchor.services.parsers.classpath;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static com.archanchor.services.parsers.classpath.FakeMavenRepository.bom;
import static com.archanchor.services.parsers.classpath.FakeMavenRepository.dependencies;
import static com.archanchor.services.parsers.classpath.FakeMavenRepository.dependency;
import static com.archanchor.services.parsers.classpath.FakeMavenRepository.managed;
import static com.archanchor.services.parsers.classpath.FakeMavenRepository.parent;
import static com.archanchor.services.parsers.classpath.FakeMavenRepository.pom;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Which jars a build file leads to (#94), through the real Maven Resolver on a repository
 * in a directory.
 */
class BuildFileLibrariesTest {

	private static final String TEST_SCOPE = "<scope>test</scope>";

	private static final String OPTIONAL = "<optional>true</optional>";

	@TempDir
	Path directory;

	private Path project;

	private FakeMavenRepository central;

	private FakeMavenRepository local;

	@BeforeEach
	void aProjectAndItsRepositories() throws IOException {
		project = Files.createDirectories(directory.resolve("projects/shop"));
		central = new FakeMavenRepository(directory.resolve("central"));
		local = new FakeMavenRepository(directory.resolve("local"));
	}

	@Test
	void aProjectWithoutABuildFileHasNoLibraries() {
		assertThat(jars()).isEmpty();
	}

	@Test
	void aLibraryUsedOnlyByTheTestsIsLeftOut() throws IOException {
		central.publish("org.acme:used:1", "").publish("org.acme:junit:1", "");
		projectDependsOn(dependency("org.acme:used:1"), dependency("org.acme:junit:1", TEST_SCOPE));

		assertThat(jars()).containsExactly("used-1.jar");
	}

	// The compiler sees them: the servlet API is provided, Lombok is often optional.
	@Test
	void theProjectsOwnProvidedAndOptionalLibrariesCount() throws IOException {
		central.publish("org.acme:servlet-api:1", "").publish("org.acme:lombok:1", "");
		projectDependsOn(dependency("org.acme:servlet-api:1", "<scope>provided</scope>"),
				dependency("org.acme:lombok:1", OPTIONAL));

		assertThat(jars()).containsExactly("servlet-api-1.jar", "lombok-1.jar");
	}

	@Test
	void whatALibraryKeepsToItselfIsLeftOut() throws IOException {
		central.publish("org.acme:orm:1",
				dependencies(dependency("org.acme:api:1"), dependency("org.acme:driver:1", "<scope>runtime</scope>"),
						dependency("org.acme:junit:1", TEST_SCOPE),
						dependency("org.acme:container:1", "<scope>provided</scope>"),
						dependency("org.acme:cache:1", OPTIONAL), dependency("org.acme:excluded:1")));
		List.of("api", "driver", "junit", "container", "cache", "excluded")
			.forEach(name -> central.publish("org.acme:" + name + ":1", ""));
		projectDependsOn(dependency("org.acme:orm:1", "<exclusions><exclusion><groupId>org.acme</groupId>"
				+ "<artifactId>excluded</artifactId></exclusion></exclusions>"));

		assertThat(jars()).containsExactlyInAnyOrder("orm-1.jar", "api-1.jar", "driver-1.jar");
	}

	@Test
	void theProjectChoosesTheVersionOfWhatALibraryBrings() throws IOException {
		central.publish("org.acme:orm:1", dependencies(dependency("org.acme:api:1")))
			.publish("org.acme:api:1", "")
			.publish("org.acme:api:2", "");
		pomOfTheProject(managed(dependency("org.acme:api:2")) + dependencies(dependency("org.acme:orm:1")));

		assertThat(jars()).containsExactly("orm-1.jar", "api-2.jar");
	}

	@Test
	void aVersionInAPropertyIsRead() throws IOException {
		central.publish("org.acme:orm:6.1", "");
		pomOfTheProject("<properties><orm.version>6.1</orm.version></properties>"
				+ dependencies(dependency("org.acme:orm:${orm.version}")));

		assertThat(jars()).containsExactly("orm-6.1.jar");
	}

	// A project imported from a subdirectory leaves its parent behind.
	@Test
	void aParentAndABomThatCannotBeFoundLeaveTheOtherLibraries() throws IOException {
		central.publish("org.acme:orm:1", "");
		pomOfTheProject(parent("shop:unpublished-parent:1") + managed(bom("shop:unpublished-bom:1"))
				+ dependencies(dependency("org.acme:managed-by-the-parent"), dependency("org.acme:orm:1")));

		assertThat(jars()).containsExactly("orm-1.jar");
	}

	@Test
	void aLibraryWithAnUndefinedVersionLeavesTheOthers() throws IOException {
		central.publish("org.acme:orm:1", "");
		projectDependsOn(dependency("org.acme:web:${nowhere.defined}"), dependency("org.acme:orm:1"));

		assertThat(jars()).containsExactly("orm-1.jar");
	}

	@Test
	void aLibraryThatCannotBeDownloadedLeavesTheOthers() throws IOException {
		central.publishPom("org.acme:lost-jar:1", "jar", dependencies(dependency("org.acme:api:1")))
			.publish("org.acme:api:1", "")
			.publish("org.acme:orm:1", "");
		projectDependsOn(dependency("org.acme:never-published:1"), dependency("org.acme:lost-jar:1"),
				dependency("org.acme:orm:1"));

		assertThat(jars()).containsExactlyInAnyOrder("api-1.jar", "orm-1.jar");
	}

	@Test
	void aRepositoryThatDoesNotAnswerLeavesWhatThisMachineHas() throws IOException {
		local.publish("org.acme:orm:1", "");
		projectDependsOn(dependency("org.acme:web:1"), dependency("org.acme:orm:1"));

		assertThat(jarsFrom("http://localhost:1/")).containsExactly("orm-1.jar");
	}

	// Maven writes down, next to a jar, the repository it came from.
	@Test
	void aJarMavenDownloadedFromAnotherRepositoryIsUsed() throws IOException {
		local.publish("org.acme:orm:1", "");
		Files.writeString(local.fileOf("org.acme:orm:1", "jar").resolveSibling("_remote.repositories"),
				"orm-1.jar>company-mirror=\norm-1.pom>company-mirror=\n");
		projectDependsOn(dependency("org.acme:orm:1"));

		assertThat(jars()).containsExactly("orm-1.jar");
	}

	@Test
	void aLibraryMayChooseItsOwnByTheVersionOfJava() throws IOException {
		central
			.publish("org.acme:orm:1",
					"<profiles><profile><id>modern</id><activation><jdk>[17,)</jdk></activation>"
							+ dependencies(dependency("org.acme:api:1")) + "</profile></profiles>")
			.publish("org.acme:api:1", "");
		projectDependsOn(dependency("org.acme:orm:1"));

		assertThat(jars()).containsExactly("orm-1.jar", "api-1.jar");
	}

	@Test
	void onlyJarsAreDownloaded() throws IOException {
		central.publishPom("org.acme:console:1", "war", dependencies(dependency("org.acme:api:1")))
			.publish("org.acme:api:1", "");
		Files.write(central.fileOf("org.acme:console:1", "war"), new byte[] { 1 });
		projectDependsOn(dependency("org.acme:console:1", "<type>war</type>"), dependency("org.acme:api:1"));

		assertThat(jars()).containsExactly("api-1.jar");
		assertThat(local.fileOf("org.acme:console:1", "war")).doesNotExist();
	}

	@Test
	void aRepositoryNamedByTheProjectOrByALibraryIsNotUsed() throws IOException {
		FakeMavenRepository elsewhere = new FakeMavenRepository(directory.resolve("elsewhere"));
		elsewhere.publish("org.acme:from-the-project:1", "").publish("org.acme:from-a-library:1", "");
		String repositories = "<repositories><repository><id>elsewhere</id><url>" + elsewhere.url()
				+ "</url></repository></repositories>";
		central.publish("org.acme:orm:1", repositories + dependencies(dependency("org.acme:from-a-library:1")));
		pomOfTheProject(
				repositories + dependencies(dependency("org.acme:from-the-project:1"), dependency("org.acme:orm:1")));

		assertThat(jars()).containsExactly("orm-1.jar");
	}

	@Test
	void aParentOutsideTheProjectIsNotRead() throws IOException {
		central.publish("org.acme:orm:1", "");
		Files.writeString(directory.resolve("projects/pom.xml"),
				pom("shop:parent:1", "pom", dependencies(dependency("org.acme:orm:1"))));
		pomOfTheProject("<parent><groupId>shop</groupId><artifactId>parent</artifactId><version>1</version>"
				+ "<relativePath>../pom.xml</relativePath></parent>");

		assertThat(jars()).isEmpty();
	}

	@Test
	void aParentInsideTheProjectIsRead() throws IOException {
		central.publish("org.acme:orm:1", "");
		Files.writeString(Files.createDirectories(project.resolve("parent")).resolve("pom.xml"),
				pom("shop:parent:1", "pom", dependencies(dependency("org.acme:orm:1"))));
		pomOfTheProject("<parent><groupId>shop</groupId><artifactId>parent</artifactId><version>1</version>"
				+ "<relativePath>parent/pom.xml</relativePath></parent>");

		assertThat(jars()).containsExactly("orm-1.jar");
	}

	@Test
	void aJarNamedByItsPathIsLookedForInTheRepositories() throws IOException {
		Path outside = Files.write(directory.resolve("outside.jar"), new byte[] { 1 });
		central.publish("org.acme:orm:1", "");
		String system = "<scope>system</scope><systemPath>" + outside + "</systemPath>";
		projectDependsOn(dependency("org.acme:outside:1", system), dependency("org.acme:orm:1", system));

		assertThat(jars()).containsExactly("orm-1.jar");
	}

	@Test
	void aBrokenPomLeavesTheGradleBuild() throws IOException {
		central.publish("org.acme:orm:1", "");
		Files.writeString(project.resolve("pom.xml"), "<project><dependencies>");
		Files.writeString(project.resolve("build.gradle"), "dependencies { implementation 'org.acme:orm:1' }");

		assertThat(jars()).containsExactly("orm-1.jar");
	}

	@Test
	void aLibraryOfAPomAndOfAGradleBuildIsListedOnce() throws IOException {
		central.publish("org.acme:orm:1", "");
		projectDependsOn(dependency("org.acme:orm:1"));
		Files.writeString(project.resolve("build.gradle"), "dependencies { implementation 'org.acme:orm:1' }");

		assertThat(jars()).containsExactly("orm-1.jar");
	}

	private void projectDependsOn(String... dependencies) throws IOException {
		pomOfTheProject(dependencies(dependencies));
	}

	private void pomOfTheProject(String body) throws IOException {
		Files.writeString(project.resolve("pom.xml"), pom("shop:shop:1", "jar", body));
	}

	private List<String> jars() {
		return jarsFrom(central.url());
	}

	private List<String> jarsFrom(String repositoryUrl) {
		MavenRepositories repositories = new MavenRepositories(directory.resolve("local").toString(),
				List.of(repositoryUrl));
		return new BuildFileLibraries(repositories).jarsOf(project)
			.stream()
			.map(jar -> jar.getFileName().toString())
			.toList();
	}

}
