package com.archanchor.services.parsers.classpath;

import lombok.extern.slf4j.Slf4j;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.DependencyManagement;
import org.apache.maven.model.Model;
import org.apache.maven.model.building.DefaultModelBuilderFactory;
import org.apache.maven.model.building.DefaultModelBuildingRequest;
import org.apache.maven.model.building.ModelBuilder;
import org.apache.maven.model.building.ModelBuildingException;
import org.apache.maven.model.building.ModelBuildingRequest;

import java.nio.file.Path;
import java.util.List;

/**
 * Works out which libraries a build declares, and in which versions, as Maven does: with
 * the pom's parent, properties, active profiles, {@code dependencyManagement} and
 * imported BOMs applied. Nothing of the build is run.
 *
 * <pre>
 * DeclaredLibraries declared = new EffectiveDependencies(repositories).ofPom(project.resolve("pom.xml"));
 * </pre>
 */
@Slf4j
final class EffectiveDependencies {

	private static final String TEST_SCOPE = "test";

	private static final String SYSTEM_SCOPE = "system";

	private static final String PROVIDED_SCOPE = "provided";

	private final ModelBuilder modelBuilder = new DefaultModelBuilderFactory().newInstance();

	private final MavenRepositories repositories;

	EffectiveDependencies(MavenRepositories repositories) {
		this.repositories = repositories;
	}

	DeclaredLibraries ofPom(Path pom) {
		return declaredBy(new DefaultModelBuildingRequest().setModelSource(new ConfinedPom(pom, pom.getParent())), pom);
	}

	/** The same for a build that is not a pom, described as one. */
	DeclaredLibraries ofModel(Model model, Path buildFile) {
		return declaredBy(new DefaultModelBuildingRequest().setRawModel(model), buildFile);
	}

	private DeclaredLibraries declaredBy(ModelBuildingRequest request, Path buildFile) {
		Model model = effectiveModel(request, buildFile);
		if (model == null) {
			return DeclaredLibraries.NONE;
		}
		List<Dependency> libraries = model.getDependencies()
			.stream()
			.filter(library -> !TEST_SCOPE.equals(library.getScope()))
			.filter(library -> hasCoordinates(library, buildFile))
			.map(EffectiveDependencies::fromARepository)
			.toList();
		return new DeclaredLibraries(libraries, managedVersions(model));
	}

	// Maven refuses a pom with an error in it, such as a dependency without a version,
	// but
	// says what it could read of it: the other dependencies still count.
	private Model effectiveModel(ModelBuildingRequest request, Path buildFile) {
		request.setValidationLevel(ModelBuildingRequest.VALIDATION_LEVEL_MINIMAL)
			.setProcessPlugins(false)
			.setSystemProperties(System.getProperties())
			.setModelResolver(new RepositoryModelResolver(repositories));
		try {
			return modelBuilder.build(request).getEffectiveModel();
		}
		catch (ModelBuildingException e) {
			log.warn("Read only part of {}: {}", buildFile, e.getMessage());
			return e.getModel();
		}
	}

	private static List<Dependency> managedVersions(Model model) {
		DependencyManagement management = model.getDependencyManagement();
		return management == null ? List.of()
				: management.getDependencies().stream().filter(EffectiveDependencies::hasCoordinates).toList();
	}

	private static boolean hasCoordinates(Dependency library, Path buildFile) {
		if (hasCoordinates(library)) {
			return true;
		}
		log.warn("Expected group:artifact:version for a library of {}, got {}:{}:{}", buildFile, library.getGroupId(),
				library.getArtifactId(), library.getVersion());
		return false;
	}

	private static boolean hasCoordinates(Dependency library) {
		return MavenRepositories.areCoordinates(library.getGroupId(), library.getArtifactId(), library.getVersion());
	}

	// A system dependency names a file on the disk of whoever builds the project. It is
	// looked for in the repositories instead, never at that path.
	private static Dependency fromARepository(Dependency library) {
		if (!SYSTEM_SCOPE.equals(library.getScope())) {
			return library;
		}
		Dependency published = library.clone();
		published.setScope(PROVIDED_SCOPE);
		published.setSystemPath(null);
		return published;
	}

}
