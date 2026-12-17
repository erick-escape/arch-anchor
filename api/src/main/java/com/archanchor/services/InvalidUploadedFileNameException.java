package com.archanchor.services;

/**
 * An uploaded file whose name does not place it inside a project of the projects root
 * (#93).
 */
public class InvalidUploadedFileNameException extends RuntimeException {

	public InvalidUploadedFileNameException(String name) {
		super("Expected a file name of the form '<project>/<path>' inside the project, got '" + name + "'");
	}

}
