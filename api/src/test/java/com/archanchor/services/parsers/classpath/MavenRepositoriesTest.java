package com.archanchor.services.parsers.classpath;

import org.eclipse.aether.ConfigurationProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Where poms and jars are looked for, and what is never asked for (#94). */
class MavenRepositoriesTest {

	@TempDir
	Path directory;

	private FakeMavenRepository central;

	private MavenRepositories repositories;

	@BeforeEach
	void aRepository() {
		central = new FakeMavenRepository(directory.resolve("central"));
		repositories = new MavenRepositories(directory.resolve("local").toString(), List.of(central.url()));
	}

	@Test
	void aPublishedPomIsCopiedToThisMachine() {
		central.publishPom("org.acme:parent:1", "pom", "");

		assertThat(repositories.pomOf("org.acme", "parent", "1"))
			.hasValueSatisfying(pom -> assertThat(pom).exists().startsWith(directory.resolve("local")));
	}

	@Test
	void aPomNobodyPublishedIsEmpty() {
		assertThat(repositories.pomOf("org.acme", "parent", "1")).isEmpty();
	}

	@ParameterizedTest
	@CsvSource({ "org.acme,../../secret,1", "org.acme,orm,1/../../..", "org.acme,orm,${version}", "org.acme,orm,",
			"org.acme,,1", ",orm,1" })
	void coordinatesAreNeitherPathsNorUndefinedProperties(String groupId, String artifactId, String version) {
		assertThat(MavenRepositories.areCoordinates(groupId, artifactId, version)).isFalse();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|',
			value = { "org.acme|orm_2.13|1.0.0.Final", "org.acme|orm|1.0+build-3", "org.acme|orm|[1.0,2.0)" })
	void versionsMayBeRangesAndCarryQualifiers(String groupId, String artifactId, String version) {
		assertThat(MavenRepositories.areCoordinates(groupId, artifactId, version)).isTrue();
	}

	// The analysis runs inside a request, and the resolver's own limit is half an hour.
	@Test
	void aRepositoryIsNotWaitedForLongerThanBefore() {
		assertThat(repositories.newSession().getConfigProperties())
			.containsEntry(ConfigurationProperties.CONNECT_TIMEOUT, 10_000)
			.containsEntry(ConfigurationProperties.REQUEST_TIMEOUT, 30_000);
	}

}
