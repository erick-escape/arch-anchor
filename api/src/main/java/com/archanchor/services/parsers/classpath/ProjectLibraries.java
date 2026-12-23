package com.archanchor.services.parsers.classpath;

import java.nio.file.Path;
import java.util.List;

/**
 * The libraries a Java project is compiled against (#94), which the symbol solver needs
 * to tell what a name written in the sources refers to. It separates how those libraries
 * are found, from build files and Maven repositories, from how types are resolved.
 *
 * <pre>
 * List&lt;Path&gt; jars = projectLibraries.jarsOf(Path.of("uploads/shop"));
 * </pre>
 */
public interface ProjectLibraries {

	/**
	 * The jars of the project whose build file is in this directory, as many as could be
	 * found: a library that is missing leaves its types unresolved, it does not fail the
	 * analysis.
	 */
	List<Path> jarsOf(Path projectRoot);

}
