package com.archanchor.services.parsers.classpath;

import lombok.extern.slf4j.Slf4j;
import org.apache.maven.RepositoryUtils;
import org.apache.maven.model.Dependency;
import org.apache.maven.repository.internal.MavenRepositorySystemUtils;
import org.eclipse.aether.ConfigurationProperties;
import org.eclipse.aether.DefaultRepositoryCache;
import org.eclipse.aether.DefaultRepositorySystemSession;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.collection.CollectRequest;
import org.eclipse.aether.connector.basic.BasicRepositoryConnectorFactory;
import org.eclipse.aether.graph.DependencyNode;
import org.eclipse.aether.impl.DefaultServiceLocator;
import org.eclipse.aether.repository.LocalRepository;
import org.eclipse.aether.repository.RemoteRepository;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResolutionException;
import org.eclipse.aether.resolution.ArtifactResult;
import org.eclipse.aether.resolution.DependencyRequest;
import org.eclipse.aether.resolution.DependencyResolutionException;
import org.eclipse.aether.resolution.DependencyResult;
import org.eclipse.aether.spi.connector.RepositoryConnectorFactory;
import org.eclipse.aether.spi.connector.transport.TransporterFactory;
import org.eclipse.aether.transport.file.FileTransporterFactory;
import org.eclipse.aether.transport.http.HttpTransporterFactory;
import org.eclipse.aether.util.repository.JreProxySelector;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * The Maven repositories libraries come from: the one on this machine first, then the
 * configured remote ones, never one that an analysed project or a library names. The only
 * class that touches Maven Resolver.
 *
 * <pre>
 * MavenRepositories repositories = new MavenRepositories("/home/ana/.m2/repository",
 *         List.of("https://repo.maven.apache.org/maven2"));
 * </pre>
 */
@Slf4j
@Component
public class MavenRepositories {

	static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);

	static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

	// A name or a version, or a range of versions; not a path, nor a ${property} that
	// nothing defines.
	private static final Pattern COORDINATE = Pattern.compile("[\\w.+\\-\\[\\](), ]+");

	private static final String JAR = "jar";

	private final RepositorySystem repositorySystem = newRepositorySystem();

	private final LocalRepository localRepository;

	private final List<RemoteRepository> remoteRepositories;

	public MavenRepositories(@Value("${archanchor.maven.local-repository}") String localRepository,
			@Value("${archanchor.maven.repositories}") List<String> repositoryUrls) {
		// A "simple" local repository takes every file that is there. The default kind
		// refuses one that Maven downloaded through a repository of another name.
		this.localRepository = new LocalRepository(Path.of(localRepository).toFile(), "simple");
		this.remoteRepositories = IntStream.range(0, repositoryUrls.size())
			.mapToObj(i -> new RemoteRepository.Builder("repository-" + i, "default", repositoryUrls.get(i)).build())
			.toList();
	}

	static boolean areCoordinates(String groupId, String artifactId, String version) {
		return Stream.of(Optional.ofNullable(groupId), Optional.ofNullable(artifactId), Optional.ofNullable(version))
			.allMatch(part -> part.filter(COORDINATE.asMatchPredicate()).isPresent());
	}

	/** The pom published under these coordinates, if any repository has it. */
	Optional<Path> pomOf(String groupId, String artifactId, String version) {
		if (!areCoordinates(groupId, artifactId, version)) {
			log.warn("Expected the group:artifact:version of a pom, got {}:{}:{}", groupId, artifactId, version);
			return Optional.empty();
		}
		ArtifactRequest pom = new ArtifactRequest(new DefaultArtifact(groupId, artifactId, "pom", version),
				remoteRepositories, null);
		try {
			return Optional.of(repositorySystem.resolveArtifact(newSession(), pom).getArtifact().getFile().toPath());
		}
		catch (ArtifactResolutionException e) {
			log.warn("Could not find the pom {}:{}:{}: {}", groupId, artifactId, version, e.getMessage());
			return Optional.empty();
		}
	}

	/**
	 * The jars of these libraries and of the ones they depend on, those that could be
	 * found.
	 */
	List<Path> jarsOf(DeclaredLibraries declared) {
		if (declared.libraries().isEmpty()) {
			return List.of();
		}
		RepositorySystemSession session = newSession();
		CollectRequest libraries = new CollectRequest(resolvable(declared.libraries(), session),
				resolvable(declared.managedVersions(), session), remoteRepositories);
		DependencyRequest request = new DependencyRequest(libraries, (node, parents) -> isJar(node));
		return resolve(session, request).getArtifactResults()
			.stream()
			.filter(ArtifactResult::isResolved)
			.map(result -> result.getArtifact().getFile().toPath())
			.toList();
	}

	// A library that cannot be found leaves its types unresolved; the rest are returned
	// with
	// the exception.
	private DependencyResult resolve(RepositorySystemSession session, DependencyRequest request) {
		try {
			return repositorySystem.resolveDependencies(session, request);
		}
		catch (DependencyResolutionException e) {
			log.warn("Some libraries could not be found: {}", e.getMessage());
			return e.getResult();
		}
	}

	private static List<org.eclipse.aether.graph.Dependency> resolvable(List<Dependency> dependencies,
			RepositorySystemSession session) {
		return dependencies.stream()
			.map(dependency -> RepositoryUtils.toDependency(dependency, session.getArtifactTypeRegistry()))
			.toList();
	}

	// Classes are read from jars, so a war or a zip a library brings is not downloaded.
	private static boolean isJar(DependencyNode node) {
		return node.getArtifact() != null && JAR.equals(node.getArtifact().getExtension());
	}

	DefaultRepositorySystemSession newSession() {
		DefaultRepositorySystemSession session = MavenRepositorySystemUtils.newSession();
		session.setLocalRepositoryManager(repositorySystem.newLocalRepositoryManager(session, localRepository));
		session.setCache(new DefaultRepositoryCache());
		session.setIgnoreArtifactDescriptorRepositories(true);
		session.setProxySelector(new JreProxySelector());
		// A library's pom may choose its dependencies by the version of Java.
		session.setSystemProperties(System.getProperties());
		session.setConfigProperty(ConfigurationProperties.CONNECT_TIMEOUT, (int) CONNECT_TIMEOUT.toMillis());
		session.setConfigProperty(ConfigurationProperties.REQUEST_TIMEOUT, (int) REQUEST_TIMEOUT.toMillis());
		return session;
	}

	private static RepositorySystem newRepositorySystem() {
		DefaultServiceLocator locator = MavenRepositorySystemUtils.newServiceLocator();
		locator.addService(RepositoryConnectorFactory.class, BasicRepositoryConnectorFactory.class);
		locator.addService(TransporterFactory.class, FileTransporterFactory.class);
		locator.addService(TransporterFactory.class, HttpTransporterFactory.class);
		return locator.getService(RepositorySystem.class);
	}

}
