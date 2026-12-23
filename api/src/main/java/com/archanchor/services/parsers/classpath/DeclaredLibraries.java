package com.archanchor.services.parsers.classpath;

import org.apache.maven.model.Dependency;

import java.util.List;

/**
 * What a build file says about the project's libraries, once its parent and its BOMs have
 * been applied: the libraries it uses, each with a version, and the versions it imposes
 * on the ones those bring along.
 */
record DeclaredLibraries(List<Dependency> libraries, List<Dependency> managedVersions) {

	static final DeclaredLibraries NONE = new DeclaredLibraries(List.of(), List.of());

}
