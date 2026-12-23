package com.archanchor.services.parsers.classpath;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The libraries a project's {@code pom.xml} or {@code build.gradle} lists.
 */
@Slf4j
@Component
public class BuildFileLibraries implements ProjectLibraries {

	private static final Pattern GRADLE_DEP_PATTERN = Pattern
		.compile("(implementation|api|compileOnly|runtimeOnly|testImplementation)\\s*['\"]([^'\"]+)['\"]");

	private static final Pattern GRADLE_GROUP_ARTIFACT_VERSION = Pattern.compile("([^:]+):([^:]+):([^:]+)");

	private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).build();

	@Override
	public List<Path> jarsOf(Path projectRoot) {
		List<String> jarPaths = new ArrayList<>();

		// Try Maven first
		Path pomFile = projectRoot.resolve("pom.xml");
		if (Files.exists(pomFile)) {
			jarPaths.addAll(resolveMavenDependencies(pomFile));
			// Add common Spring Boot transitive dependencies that our simple resolver
			// misses
			jarPaths.addAll(resolveSpringBootTransitiveDependencies(pomFile));
		}

		// Try Gradle
		Path gradleBuild = projectRoot.resolve("build.gradle");
		Path gradleBuildKts = projectRoot.resolve("build.gradle.kts");
		if (Files.exists(gradleBuild)) {
			jarPaths.addAll(resolveGradleDependencies(gradleBuild));
		}
		else if (Files.exists(gradleBuildKts)) {
			jarPaths.addAll(resolveGradleDependencies(gradleBuildKts));
		}

		return jarPaths.stream().map(Paths::get).filter(BuildFileLibraries::isJar).toList();
	}

	/**
	 * Resolves common Spring Boot transitive dependencies that our simple resolver misses
	 */
	private List<String> resolveSpringBootTransitiveDependencies(Path pomFile) {
		List<String> jarPaths = new ArrayList<>();

		try {
			String pomContent = Files.readString(pomFile);

			// Check if this is a Spring Boot project with data-jpa
			if (pomContent.contains("spring-boot-starter-data-jpa")) {
				// Add Jakarta persistence API
				String jakartaPersistenceJar = downloadMavenArtifact("jakarta.persistence", "jakarta.persistence-api",
						"3.1.0");
				if (jakartaPersistenceJar != null) {
					jarPaths.add(jakartaPersistenceJar);
					log.debug("Added Jakarta Persistence API JAR: {}", jakartaPersistenceJar);
				}
			}

			// Check if this is a Spring Boot web project
			if (pomContent.contains("spring-boot-starter-web")) {
				// Add Spring Web annotations
				String springWebJar = downloadMavenArtifact("org.springframework", "spring-web", "6.1.13");
				if (springWebJar != null) {
					jarPaths.add(springWebJar);
					log.debug("Added Spring Web JAR: {}", springWebJar);
				}
			}

			log.info("Added {} Spring Boot transitive dependencies", jarPaths.size());

		}
		catch (Exception e) {
			log.error("Error resolving Spring Boot transitive dependencies: {}", e.getMessage());
		}

		return jarPaths;
	}

	/**
	 * Resolves Maven dependencies from pom.xml
	 */
	private List<String> resolveMavenDependencies(Path pomFile) {
		List<String> jarPaths = new ArrayList<>();

		try {
			log.info("Resolving Maven dependencies from: {}", pomFile);

			// Parse pom.xml
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			DocumentBuilder builder = factory.newDocumentBuilder();
			Document doc = builder.parse(pomFile.toFile());
			doc.getDocumentElement().normalize();

			// Get properties for version resolution
			Map<String, String> properties = extractMavenProperties(doc);

			// Extract dependencies
			NodeList dependencyNodes = doc.getElementsByTagName("dependency");

			for (int i = 0; i < dependencyNodes.getLength(); i++) {
				Node dependencyNode = dependencyNodes.item(i);
				if (dependencyNode.getNodeType() == Node.ELEMENT_NODE) {
					Element dependency = (Element) dependencyNode;

					String groupId = getElementText(dependency, "groupId");
					String artifactId = getElementText(dependency, "artifactId");
					String version = getElementText(dependency, "version");
					String scope = getElementText(dependency, "scope");

					// Skip test dependencies
					if ("test".equals(scope)) {
						continue;
					}

					// Resolve property placeholders
					if (version != null && version.startsWith("${")) {
						String propKey = version.substring(2, version.length() - 1);
						version = properties.getOrDefault(propKey, version);
					}

					if (groupId != null && artifactId != null && version != null) {
						String jarPath = downloadMavenArtifact(groupId, artifactId, version);
						if (jarPath != null) {
							jarPaths.add(jarPath);
						}
					}
				}
			}

			// Also check dependency management section
			NodeList depMgmtNodes = doc.getElementsByTagName("dependencyManagement");
			if (depMgmtNodes.getLength() > 0) {
				NodeList managedDeps = ((Element) depMgmtNodes.item(0)).getElementsByTagName("dependency");
				for (int i = 0; i < managedDeps.getLength(); i++) {
					Node dependencyNode = managedDeps.item(i);
					if (dependencyNode.getNodeType() == Node.ELEMENT_NODE) {
						Element dependency = (Element) dependencyNode;

						String groupId = getElementText(dependency, "groupId");
						String artifactId = getElementText(dependency, "artifactId");
						String version = getElementText(dependency, "version");
						String scope = getElementText(dependency, "scope");

						// Skip test dependencies
						if ("test".equals(scope)) {
							continue;
						}

						// Resolve property placeholders
						if (version != null && version.startsWith("${")) {
							String propKey = version.substring(2, version.length() - 1);
							version = properties.getOrDefault(propKey, version);
						}

						if (groupId != null && artifactId != null && version != null) {
							String jarPath = downloadMavenArtifact(groupId, artifactId, version);
							if (jarPath != null) {
								jarPaths.add(jarPath);
							}
						}
					}
				}
			}

			log.info("Resolved {} Maven dependencies", jarPaths.size());

		}
		catch (Exception e) {
			log.error("Error resolving Maven dependencies: {}", e.getMessage(), e);
		}

		return jarPaths;
	}

	/**
	 * Resolves Gradle dependencies from build.gradle
	 */
	private List<String> resolveGradleDependencies(Path buildFile) {
		List<String> jarPaths = new ArrayList<>();

		try {
			log.info("Resolving Gradle dependencies from: {}", buildFile);

			String buildContent = Files.readString(buildFile);

			// Extract dependencies using regex patterns
			Matcher matcher = GRADLE_DEP_PATTERN.matcher(buildContent);

			while (matcher.find()) {
				String configuration = matcher.group(1);
				String dependency = matcher.group(2);

				// Skip test configurations
				if (configuration.toLowerCase().contains("test")) {
					continue;
				}

				// Parse group:artifact:version format
				Matcher gavMatcher = GRADLE_GROUP_ARTIFACT_VERSION.matcher(dependency);
				if (gavMatcher.matches()) {
					String groupId = gavMatcher.group(1);
					String artifactId = gavMatcher.group(2);
					String version = gavMatcher.group(3);

					String jarPath = downloadMavenArtifact(groupId, artifactId, version);
					if (jarPath != null) {
						jarPaths.add(jarPath);
					}
				}
			}

			log.info("Resolved {} Gradle dependencies", jarPaths.size());

		}
		catch (Exception e) {
			log.error("Error resolving Gradle dependencies: {}", e.getMessage(), e);
		}

		return jarPaths;
	}

	/**
	 * Downloads a Maven artifact from repositories
	 */
	private String downloadMavenArtifact(String groupId, String artifactId, String version) {
		try {
			// Check if already exists in local Maven repository
			String userHome = System.getProperty("user.home");
			Path localRepo = Paths.get(userHome, ".m2", "repository");
			Path artifactPath = localRepo.resolve(groupId.replace('.', '/'))
				.resolve(artifactId)
				.resolve(version)
				.resolve(artifactId + "-" + version + ".jar");

			if (Files.exists(artifactPath)) {
				log.debug("Found local artifact: {}", artifactPath);
				return artifactPath.toString();
			}

			// Try to download from Maven Central
			String[] repositories = { "https://repo.maven.apache.org/maven2",
					"https://repository.apache.org/content/repositories/releases", "https://repo.spring.io/release" };

			for (String repoUrl : repositories) {
				String downloadUrl = constructMavenUrl(repoUrl, groupId, artifactId, version);

				try {
					HttpRequest request = HttpRequest.newBuilder()
						.uri(URI.create(downloadUrl))
						.timeout(Duration.ofSeconds(30))
						.GET()
						.build();

					HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());

					if (response.statusCode() == 200) {
						// Create directories
						Files.createDirectories(artifactPath.getParent());

						// Write the JAR file
						Files.write(artifactPath, response.body());

						log.info("Downloaded artifact: {}:{} from {}", groupId, artifactId, repoUrl);
						return artifactPath.toString();
					}
				}
				catch (Exception e) {
					log.debug("Failed to download from {}: {}", repoUrl, e.getMessage());
				}
			}

			log.warn("Could not download artifact: {}:{}:{}", groupId, artifactId, version);

		}
		catch (Exception e) {
			log.error("Error downloading artifact {}:{}:{}: {}", groupId, artifactId, version, e.getMessage());
		}

		return null;
	}

	/**
	 * Constructs Maven repository URL for artifact
	 */
	private String constructMavenUrl(String baseUrl, String groupId, String artifactId, String version) {
		String groupPath = groupId.replace('.', '/');
		return String.format("%s/%s/%s/%s/%s-%s.jar", baseUrl, groupPath, artifactId, version, artifactId, version);
	}

	/**
	 * Extracts Maven properties from pom.xml
	 */
	private Map<String, String> extractMavenProperties(Document doc) {
		Map<String, String> properties = new HashMap<>();

		NodeList propertiesNodes = doc.getElementsByTagName("properties");
		if (propertiesNodes.getLength() > 0) {
			Element propertiesElement = (Element) propertiesNodes.item(0);
			NodeList propertyNodes = propertiesElement.getChildNodes();

			for (int i = 0; i < propertyNodes.getLength(); i++) {
				Node propertyNode = propertyNodes.item(i);
				if (propertyNode.getNodeType() == Node.ELEMENT_NODE) {
					Element property = (Element) propertyNode;
					String name = property.getTagName();
					String value = property.getTextContent();
					properties.put(name, value);
				}
			}
		}

		// Add some common Spring Boot properties
		if (!properties.containsKey("spring-boot.version")) {
			properties.put("spring-boot.version", "3.3.5");
		}
		if (!properties.containsKey("spring.version")) {
			properties.put("spring.version", "6.1.13");
		}

		return properties;
	}

	/**
	 * Gets element text content safely
	 */
	private String getElementText(Element parent, String tagName) {
		NodeList nodes = parent.getElementsByTagName(tagName);
		if (nodes.getLength() > 0) {
			return nodes.item(0).getTextContent().trim();
		}
		return null;
	}

	private static boolean isJar(Path path) {
		return Files.exists(path) && path.toString().endsWith(".jar");
	}

}
