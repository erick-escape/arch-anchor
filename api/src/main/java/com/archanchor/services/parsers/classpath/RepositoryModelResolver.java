package com.archanchor.services.parsers.classpath;

import org.apache.maven.model.Dependency;
import org.apache.maven.model.Model;
import org.apache.maven.model.Parent;
import org.apache.maven.model.Repository;
import org.apache.maven.model.building.ModelSource;
import org.apache.maven.model.building.StringModelSource;
import org.apache.maven.model.io.xpp3.MavenXpp3Writer;
import org.apache.maven.model.resolution.ModelResolver;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.file.Path;

/**
 * Finds the parents and the BOMs a pom refers to, for Maven's model builder. One that
 * cannot be found is answered with an empty pom: it then says nothing, and what the
 * project's own pom says still counts. A project imported from a subdirectory often has a
 * parent that was never published.
 */
final class RepositoryModelResolver implements ModelResolver {

	private final MavenRepositories repositories;

	RepositoryModelResolver(MavenRepositories repositories) {
		this.repositories = repositories;
	}

	@Override
	public ModelSource resolveModel(String groupId, String artifactId, String version) {
		return repositories.pomOf(groupId, artifactId, version)
			.<ModelSource>map(RepositoryModelResolver::published)
			.orElseGet(() -> empty(groupId, artifactId, version));
	}

	@Override
	public ModelSource resolveModel(Parent parent) {
		return resolveModel(parent.getGroupId(), parent.getArtifactId(), parent.getVersion());
	}

	@Override
	public ModelSource resolveModel(Dependency bom) {
		return resolveModel(bom.getGroupId(), bom.getArtifactId(), bom.getVersion());
	}

	// The repositories a pom declares are not used: an analysed project may be anyone's,
	// and must not choose which hosts the server connects to.
	@Override
	public void addRepository(Repository repository) {
	}

	@Override
	public void addRepository(Repository repository, boolean replace) {
	}

	@Override
	public ModelResolver newCopy() {
		return this;
	}

	private static ModelSource published(Path pom) {
		return new ConfinedPom(pom, pom.getParent());
	}

	private static ModelSource empty(String groupId, String artifactId, String version) {
		Model model = new Model();
		model.setModelVersion("4.0.0");
		model.setGroupId(groupId);
		model.setArtifactId(artifactId);
		model.setVersion(version);
		model.setPackaging("pom");
		StringWriter pom = new StringWriter();
		try {
			new MavenXpp3Writer().write(pom, model);
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return new StringModelSource(pom.toString());
	}

}
