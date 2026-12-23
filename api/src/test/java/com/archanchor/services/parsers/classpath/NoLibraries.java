package com.archanchor.services.parsers.classpath;

import java.nio.file.Path;
import java.util.List;

/**
 * Stand-in for the lookup of a project's libraries: every project has none. For tests
 * that parse real sources which use only the JDK, so that they can never reach the
 * network.
 *
 * <pre>
 * JavaParserService javaParserService = new JavaParserService(new NoLibraries());
 * </pre>
 */
public final class NoLibraries implements ProjectLibraries {

	@Override
	public List<Path> jarsOf(Path projectRoot) {
		return List.of();
	}

}
