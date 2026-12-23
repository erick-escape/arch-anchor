package com.archanchor.services;

import com.archanchor.domains.dependency.Dependency;
import com.archanchor.services.parsers.classpath.NoLibraries;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression suite for issue #94. The parser also looked types up among the libraries
 * Arch Anchor itself runs on, Spring among them, so a wildcard import of a Spring type
 * was understood in a project that has no Spring, and one of another framework was not.
 */
class OnlyTheProjectsLibrariesTest {

	@TempDir
	Path project;

	private final JavaParserService javaParserService = new JavaParserService(new NoLibraries());

	@Test
	void aTypeOfArchAnchorsOwnLibrariesIsUnknownToAProjectWithoutThem() throws IOException {
		assertThat(packagesUsedBy("""
				import javax.inject.*;
				import org.springframework.web.bind.annotation.*;

				@RestController
				public class Orders {
				    @Inject
				    private String name;
				}
				""")).isEmpty();
	}

	@Test
	void everyTypeOfTheJdkIsKnown() throws IOException {
		assertThat(packagesUsedBy("""
				import com.sun.net.httpserver.*;
				import java.sql.*;
				import javax.swing.*;
				import org.w3c.dom.*;

				public class Orders {
				    private HttpServer server;
				    private Connection connection;
				    private JFrame window;
				    private Document document;
				}
				""")).containsExactlyInAnyOrder("com.sun.net.httpserver", "java.sql", "javax.swing", "org.w3c.dom");
	}

	private List<String> packagesUsedBy(String source) throws IOException {
		Files.writeString(project.resolve("pom.xml"), "<project/>");
		Path file = project.resolve("src/main/java/shop/Orders.java");
		Files.createDirectories(file.getParent());
		Files.writeString(file, "package shop;\n\n" + source);
		return javaParserService.getDependencies(file).stream().map(Dependency::getPackageName).toList();
	}

}
