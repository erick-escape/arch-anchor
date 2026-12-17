package com.archanchor.controllers;

/**
 * An uploaded file that passed the name check but could not be written; answered as a
 * failure, never as a successful upload (#93).
 */
class UploadedFileNotSavedException extends RuntimeException {

	UploadedFileNotSavedException(String name, Exception cause) {
		super("Could not save the uploaded file '" + name + "': " + cause.getMessage(), cause);
	}

}
