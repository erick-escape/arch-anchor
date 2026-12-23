package com.archanchor.services;

import com.archanchor.domains.dependency.Dependency;
import com.archanchor.domains.dependency.Type;
import com.archanchor.services.parsers.classpath.BuildFileLibraries;
import com.archanchor.services.parsers.classpath.FakeMavenRepository;
import com.archanchor.services.parsers.classpath.MavenRepositories;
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
 * Regression suite for issue #94. A type imported with a wildcard is found only in a jar,
 * and the jar was downloaded only when the build file listed it, or when the project
 * mentioned one of two Spring Boot starters. Every project here uses a type that reaches
 * it through a library its build file does not list.
 */
class TransitiveLibraryTypesTest {

	@TempDir
	Path directory;

	private Path project;

	private FakeMavenRepository central;

	private JavaParserService javaParserService;

	@BeforeEach
	void aProjectAndARepository() throws IOException {
		project = Files.createDirectories(directory.resolve("shop"));
		central = new FakeMavenRepository(directory.resolve("central"));
		javaParserService = new JavaParserService(new BuildFileLibraries(
				new MavenRepositories(directory.resolve("local").toString(), List.of(central.url()))));
	}

	@Test
	void aSpringBoot3ProjectUsesJakartaPersistence() throws IOException {
		publishSpringBoot("3.3.4", "jakarta.persistence:jakarta.persistence-api:3.1.0", "jakarta.persistence");
		springBootProject("3.3.4");

		assertThat(typesUsedByAnEntityOf("jakarta.persistence")).containsExactlyInAnyOrder("jakarta.persistence.Entity",
				"jakarta.persistence.Id");
	}

	// The jar added for every project with this starter was Jakarta's, which has no javax
	// type.
	@Test
	void aSpringBoot2ProjectUsesJavaxPersistence() throws IOException {
		publishSpringBoot("2.7.18", "jakarta.persistence:jakarta.persistence-api:2.2.3", "javax.persistence");
		springBootProject("2.7.18");

		assertThat(typesUsedByAnEntityOf("javax.persistence")).containsExactlyInAnyOrder("javax.persistence.Entity",
				"javax.persistence.Id");
	}

	@Test
	void aQuarkusProjectIsReadLikeASpringBootOne() throws IOException {
		publishQuarkus();
		buildFile("pom.xml", pom("shop:shop:1", "jar", managed(bom("io.quarkus.platform:quarkus-bom:3.15.1"))
				+ dependencies(dependency("io.quarkus:quarkus-hibernate-orm"))));

		assertThat(typesUsedByAnEntityOf("jakarta.persistence")).containsExactlyInAnyOrder("jakarta.persistence.Entity",
				"jakarta.persistence.Id");
	}

	@Test
	void aGradleProjectIsReadLikeAMavenOne() throws IOException {
		publishQuarkus();
		buildFile("build.gradle", """
				dependencies {
				    implementation enforcedPlatform('io.quarkus.platform:quarkus-bom:3.15.1')
				    implementation 'io.quarkus:quarkus-hibernate-orm'
				}
				""");

		assertThat(typesUsedByAnEntityOf("jakarta.persistence")).containsExactlyInAnyOrder("jakarta.persistence.Entity",
				"jakarta.persistence.Id");
	}

	@Test
	void aGradleProjectInKotlinIsReadLikeAMavenOne() throws IOException {
		publishQuarkus();
		buildFile("build.gradle.kts", """
				dependencies {
				    implementation(platform("io.quarkus.platform:quarkus-bom:3.15.1"))
				    implementation("io.quarkus:quarkus-hibernate-orm")
				}
				""");

		assertThat(typesUsedByAnEntityOf("jakarta.persistence")).containsExactlyInAnyOrder("jakarta.persistence.Entity",
				"jakarta.persistence.Id");
	}

	private void publishSpringBoot(String version, String persistenceApi, String persistencePackage) {
		String starter = "org.springframework.boot:spring-boot-starter-data-jpa:" + version;
		central.publishPom("org.springframework.boot:spring-boot-starter-parent:" + version, "pom",
				managed(dependency(starter)));
		central.publish(starter, dependencies(dependency(persistenceApi)));
		central.publish(persistenceApi, "", persistencePackage + ".Entity", persistencePackage + ".Id");
	}

	private void springBootProject(String version) throws IOException {
		buildFile("pom.xml",
				pom("shop:shop:1", "jar", parent("org.springframework.boot:spring-boot-starter-parent:" + version)
						+ dependencies(dependency("org.springframework.boot:spring-boot-starter-data-jpa"))));
	}

	// The API is two libraries away, and only the BOM says in which version.
	private void publishQuarkus() {
		central.publishPom("io.quarkus.platform:quarkus-bom:3.15.1", "pom",
				managed(dependency("io.quarkus:quarkus-hibernate-orm:3.15.1"),
						dependency("jakarta.persistence:jakarta.persistence-api:3.1.0")));
		central.publish("io.quarkus:quarkus-hibernate-orm:3.15.1",
				dependencies(dependency("org.hibernate.orm:hibernate-core:6.6.1")));
		central.publish("org.hibernate.orm:hibernate-core:6.6.1",
				dependencies(dependency("jakarta.persistence:jakarta.persistence-api:3.0.0")));
		central.publish("jakarta.persistence:jakarta.persistence-api:3.1.0", "", "jakarta.persistence.Entity",
				"jakarta.persistence.Id");
	}

	private void buildFile(String name, String content) throws IOException {
		Files.writeString(project.resolve(name), content);
	}

	private List<String> typesUsedByAnEntityOf(String persistencePackage) throws IOException {
		Path entity = project.resolve("src/main/java/shop/model/Order.java");
		Files.createDirectories(entity.getParent());
		Files.writeString(entity, """
				package shop.model;

				import %s.*;

				@Entity
				public class Order {
				    @Id
				    private long number;
				}
				""".formatted(persistencePackage));
		return javaParserService.getDependencies(entity)
			.stream()
			.filter(dependency -> dependency.getPackageName().equals(persistencePackage))
			.map(Dependency::getTypes)
			.flatMap(List::stream)
			.map(Type::getFullyQualifiedName)
			.toList();
	}

}
