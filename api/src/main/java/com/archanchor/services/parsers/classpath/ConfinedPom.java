package com.archanchor.services.parsers.classpath;

import org.apache.maven.model.building.FileModelSource;
import org.apache.maven.model.building.ModelSource2;

import java.io.IOException;
import java.nio.file.Path;

/**
 * A pom whose parent is looked for on disk only inside one directory. A pom says where
 * its parent is ({@code relativePath}), and an analysed project may be anyone's, so a
 * path that leaves the project is not followed: that parent is looked for in the
 * repositories, like any other.
 *
 * <pre>
 * ModelSource pom = new ConfinedPom(project.resolve("pom.xml"), project);
 * </pre>
 */
final class ConfinedPom extends FileModelSource {

	private final Path directory;

	ConfinedPom(Path pom, Path directory) {
		super(pom.toFile());
		this.directory = directory;
	}

	@Override
	public ModelSource2 getRelatedSource(String relativePath) {
		ModelSource2 related = super.getRelatedSource(relativePath);
		if (!(related instanceof FileModelSource file) || !isInside(file.getFile().toPath())) {
			return null;
		}
		return new ConfinedPom(file.getFile().toPath(), directory);
	}

	// Compared as real paths, so that a link does not lead out of the directory either.
	private boolean isInside(Path pom) {
		try {
			return pom.toRealPath().startsWith(directory.toRealPath());
		}
		catch (IOException e) {
			return false;
		}
	}

	// Two poms are the same source when they are the same file, as for any
	// FileModelSource:
	// Maven compares sources to tell a pom that is its own parent.
	@Override
	public boolean equals(Object other) {
		return super.equals(other);
	}

	@Override
	public int hashCode() {
		return super.hashCode();
	}

}
