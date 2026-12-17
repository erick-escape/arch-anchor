package com.archanchor.controllers;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import com.archanchor.domains.analysis.InvalidAnalysisSettingsException;
import com.archanchor.domains.rating.InvalidRatingWeightsException;
import com.archanchor.dto.projects.AnalysisSettingsDTO;
import com.archanchor.dto.projects.ImportSourceDTO;
import com.archanchor.dto.projects.ProjectAnalysesDTO;
import com.archanchor.dto.projects.ProjectDetailDTO;
import com.archanchor.dto.projects.ProjectsListResponseDTO;
import com.archanchor.dto.projects.RatingWeightsDTO;
import com.archanchor.services.InvalidProjectNameException;
import com.archanchor.services.InvalidUploadedFileNameException;
import com.archanchor.services.ProjectNotFoundException;
import com.archanchor.services.ProjectService;
import com.archanchor.services.ProjectsDirectory;
import com.archanchor.services.parsers.ProjectWithoutClassesException;
import com.archanchor.services.repositoryImport.ImportSourceStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api")
public class ProjectController {

	private final ProjectService projectService;

	private final ProjectsDirectory projectsDirectory;

	private final ImportSourceStore importSourceStore;

	public ProjectController(ProjectService projectService, ProjectsDirectory projectsDirectory,
			ImportSourceStore importSourceStore) {
		this.projectService = projectService;
		this.projectsDirectory = projectsDirectory;
		this.importSourceStore = importSourceStore;
	}

	@GetMapping("/projects")
	public ProjectsListResponseDTO listProjects() throws IOException {
		List<ProjectDetailDTO> projects = projectsDirectory.listProjectNames()
			.stream()
			.map(name -> new ProjectDetailDTO(name,
					importSourceStore.sourceOf(name).map(ImportSourceDTO::of).orElse(null)))
			.toList();
		return new ProjectsListResponseDTO(projects);
	}

	/**
	 * Saves the files of an uploaded folder, each under its path in the folder. Every
	 * name is checked before any file is written, so a request with one file outside a
	 * project leaves nothing behind (#93).
	 */
	@PostMapping("/upload")
	public void postProject(@RequestParam("files") MultipartFile[] files) {
		List<Path> targets = Arrays.stream(files)
			.map(file -> projectsDirectory.resolveUploadedFile(file.getOriginalFilename()))
			.toList();
		for (int index = 0; index < files.length; index++) {
			save(files[index], targets.get(index));
		}
	}

	private static void save(MultipartFile file, Path target) {
		try {
			Files.createDirectories(target.getParent());
			file.transferTo(target);
		}
		catch (IOException e) {
			throw new UploadedFileNotSavedException(file.getOriginalFilename(), e);
		}
	}

	@DeleteMapping("/projects/{projectName}")
	public String deleteProject(@PathVariable String projectName) {
		try {
			if (projectsDirectory.deleteProject(projectName)) {
				projectService.forgetSettingsOf(projectName);
				importSourceStore.forget(projectName);
				return "Project " + projectName + " deleted successfully!";
			}
			else {
				throw new IllegalArgumentException("Project not found or is not a directory");
			}
		}
		catch (Exception e) {
			throw new RuntimeException("Failed to delete project: " + e.getMessage());
		}
	}

	/**
	 * Analyses a project from its sources. A project that does not exist is a 404; one
	 * with nothing in it to analyse a 422 whose detail says what was looked for (#87).
	 */
	@PostMapping("/analyze")
	public ProjectAnalysesDTO analyzeProject(@RequestParam String projectName) throws IOException {
		requireProject(projectName);
		return projectService.analyzeProject(projectName, projectsDirectory.resolveProject(projectName).toString());
	}

	/** The weights of the project's election and recommendation rate (#27). */
	@GetMapping("/projects/{projectName}/rating-weights")
	public RatingWeightsDTO ratingWeights(@PathVariable String projectName) {
		requireProject(projectName);
		return RatingWeightsDTO.of(projectService.ratingWeightsOf(projectName));
	}

	/**
	 * Replaces the project's weights; if it is the analysed project, its saved modules
	 * are re-elected and the recommendations refreshed before this returns (#27).
	 */
	@PutMapping("/projects/{projectName}/rating-weights")
	public RatingWeightsDTO updateRatingWeights(@PathVariable String projectName,
			@RequestBody RatingWeightsDTO weights) {
		requireProject(projectName);
		return RatingWeightsDTO.of(projectService.updateRatingWeights(projectName, weights.toRatingWeights()));
	}

	/** What the analyses recommend and show for the project (#36). */
	@GetMapping("/projects/{projectName}/analysis-settings")
	public AnalysisSettingsDTO analysisSettings(@PathVariable String projectName) {
		requireProject(projectName);
		return AnalysisSettingsDTO.of(projectService.analysisSettingsOf(projectName));
	}

	/**
	 * Replaces the project's analysis settings; if it is the analysed project, the
	 * recommendations are refreshed before this returns (#36).
	 */
	@PutMapping("/projects/{projectName}/analysis-settings")
	public AnalysisSettingsDTO updateAnalysisSettings(@PathVariable String projectName,
			@RequestBody AnalysisSettingsDTO settings) {
		requireProject(projectName);
		return AnalysisSettingsDTO
			.of(projectService.updateAnalysisSettings(projectName, settings.toAnalysisSettings()));
	}

	@ExceptionHandler({ InvalidRatingWeightsException.class, InvalidAnalysisSettingsException.class,
			InvalidProjectNameException.class, InvalidUploadedFileNameException.class })
	ProblemDetail rejectInvalidInput(RuntimeException failure) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, failure.getMessage());
	}

	@ExceptionHandler(UploadedFileNotSavedException.class)
	ProblemDetail reportUnsavedFile(UploadedFileNotSavedException failure) {
		log.error("ProjectController -> postProject: ", failure);
		return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, failure.getMessage());
	}

	@ExceptionHandler(ProjectNotFoundException.class)
	ProblemDetail reportUnknownProject(ProjectNotFoundException failure) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, failure.getMessage());
	}

	@ExceptionHandler(ProjectWithoutClassesException.class)
	ProblemDetail reportNothingToAnalyse(ProjectWithoutClassesException failure) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, failure.getMessage());
	}

	private void requireProject(String projectName) {
		if (!Files.isDirectory(projectsDirectory.resolveProject(projectName))) {
			throw new ProjectNotFoundException(projectName);
		}
	}

}
