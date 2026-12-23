package com.archanchor.services.parsers.classpath;

import javassist.CannotCompileException;
import javassist.ClassPool;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * A Maven repository in a directory, laid out as Maven Central is and read through a
 * {@code file:} URL, so that the real resolver runs without a network (#94). Its
 * libraries hold empty classes made for the test.
 *
 * <pre>
 * FakeMavenRepository central = new FakeMavenRepository(directory);
 * central.publish("org.acme:orm:1.0", dependencies(dependency("org.acme:orm-api:2.0")));
 * central.publish("org.acme:orm-api:2.0", "", "org.acme.orm.Entity");
 * </pre>
 */
public final class FakeMavenRepository {

	private final Path directory;

	public FakeMavenRepository(Path directory) {
		this.directory = directory;
	}

	public String url() {
		return directory.toUri().toString();
	}

	/** Publishes a pom with this body, and a jar with these classes. */
	public FakeMavenRepository publish(String coordinates, String pomBody, String... classNames) {
		publishPom(coordinates, "jar", pomBody);
		write(fileOf(coordinates, "jar"), jarOf(List.of(classNames)));
		return this;
	}

	/**
	 * Publishes a pom that has no jar: a parent, a BOM, or a library whose jar is lost.
	 */
	public FakeMavenRepository publishPom(String coordinates, String packaging, String pomBody) {
		write(fileOf(coordinates, "pom"), pom(coordinates, packaging, pomBody).getBytes());
		return this;
	}

	/** Where the repository keeps a file of these coordinates, published or not. */
	public Path fileOf(String coordinates, String extension) {
		String[] part = coordinates.split(":");
		return directory.resolve(part[0].replace('.', '/'))
			.resolve(part[1])
			.resolve(part[2])
			.resolve(part[1] + "-" + part[2] + "." + extension);
	}

	public static String pom(String coordinates, String packaging, String body) {
		return "<project><modelVersion>4.0.0</modelVersion>" + gav(coordinates) + "<packaging>" + packaging
				+ "</packaging>" + body + "</project>";
	}

	public static String parent(String coordinates) {
		return "<parent>" + gav(coordinates) + "<relativePath/></parent>";
	}

	public static String dependencies(String... dependencies) {
		return "<dependencies>" + String.join("", dependencies) + "</dependencies>";
	}

	public static String managed(String... dependencies) {
		return "<dependencyManagement>" + dependencies(dependencies) + "</dependencyManagement>";
	}

	/**
	 * {@code dependency("g:a:1", "<scope>test</scope>")}; the version may be left out.
	 */
	public static String dependency(String coordinates, String... elements) {
		return "<dependency>" + gav(coordinates) + String.join("", elements) + "</dependency>";
	}

	public static String bom(String coordinates) {
		return dependency(coordinates, "<type>pom</type>", "<scope>import</scope>");
	}

	private static String gav(String coordinates) {
		String[] part = coordinates.split(":");
		String version = part.length > 2 ? "<version>" + part[2] + "</version>" : "";
		return "<groupId>" + part[0] + "</groupId><artifactId>" + part[1] + "</artifactId>" + version;
	}

	private static byte[] jarOf(List<String> classNames) {
		var bytes = new java.io.ByteArrayOutputStream();
		try (ZipOutputStream jar = new ZipOutputStream(bytes)) {
			for (String className : classNames) {
				jar.putNextEntry(new ZipEntry(className.replace('.', '/') + ".class"));
				jar.write(new ClassPool(true).makeClass(className).toBytecode());
			}
		}
		catch (IOException | CannotCompileException e) {
			throw new IllegalStateException("Expected classes that can be generated, got " + classNames, e);
		}
		return bytes.toByteArray();
	}

	private static void write(Path file, byte[] content) {
		try {
			Files.createDirectories(file.getParent());
			Files.write(file, content);
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

}
