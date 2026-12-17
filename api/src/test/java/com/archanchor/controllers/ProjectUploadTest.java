package com.archanchor.controllers;

import com.archanchor.services.architecturalAnalyses.AnalysedShopFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** POST /api/upload keeps every file of a folder inside the projects directory (#93). */
class ProjectUploadTest {

	@TempDir
	Path workspace;

	private Path projectsRoot;

	private ShopBackend backend;

	@BeforeEach
	void setUp() {
		projectsRoot = workspace.resolve("uploads");
		backend = ShopBackend.analysed(AnalysedShopFixture::webAndPersistence, projectsRoot);
	}

	@Test
	void savesEachFileUnderItsPathInTheFolder() throws Exception {
		upload(source("bookstore/pom.xml", "<project/>"), source("bookstore/src/Book.java", "class Book {}"))
			.andExpect(status().isOk());

		assertThat(projectsRoot.resolve("bookstore/pom.xml")).hasContent("<project/>");
		assertThat(projectsRoot.resolve("bookstore/src/Book.java")).hasContent("class Book {}");
	}

	@Test
	void refusesTheWholeRequestWhenOneFileWouldLandOutsideTheProjectsDirectory() throws Exception {
		upload(source("bookstore/src/Book.java", "class Book {}"), source("../escaped/Evil.java", "class Evil {}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.detail").value(containsString("'../escaped/Evil.java'")));

		assertThat(workspace.resolve("escaped")).doesNotExist();
		assertThat(projectsRoot.resolve("bookstore")).doesNotExist();
	}

	// Saved under a dot-directory, the project would never be listed: it would vanish.
	@Test
	void refusesAFolderWhoseNameStartsWithADot() throws Exception {
		upload(source(".hidden/Book.java", "class Book {}")).andExpect(status().isBadRequest());

		assertThat(projectsRoot.resolve(".hidden")).doesNotExist();
	}

	// A failed write used to be logged and answered with 200, so the web reported
	// success.
	@Test
	void reportsAFileThatCouldNotBeSaved() throws Exception {
		Files.createDirectories(projectsRoot.resolve("bookstore/src"));

		upload(source("bookstore/src", "a file where a directory is")).andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.detail").value(containsString("'bookstore/src'")));
	}

	private ResultActions upload(MockMultipartFile... files) throws Exception {
		MockMultipartHttpServletRequestBuilder request = multipart("/api/upload");
		for (MockMultipartFile file : files) {
			request.file(file);
		}
		return backend.mockMvc.perform(request);
	}

	private static MockMultipartFile source(String path, String content) {
		return new MockMultipartFile("files", path, "text/plain", content.getBytes(StandardCharsets.UTF_8));
	}

}
