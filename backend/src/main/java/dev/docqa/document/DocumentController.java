package dev.docqa.document;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import dev.docqa.learning.LearningWorker;
import dev.docqa.user.AppUser;

@RestController
@RequestMapping("/api/documents")
public class DocumentController {

	public record Library(List<DocumentService.DocumentSummary> documents, boolean modelAvailable) {
	}

	public record Uploaded(UUID id) {
	}

	private final DocumentService documents;
	private final LearningWorker worker;

	public DocumentController(DocumentService documents, LearningWorker worker) {
		this.documents = documents;
		this.worker = worker;
	}

	@GetMapping
	public Library list(@AuthenticationPrincipal AppUser user) {
		return new Library(documents.list(user.getId()), worker.isModelAvailable());
	}

	@PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@ResponseStatus(HttpStatus.CREATED)
	public Uploaded upload(@AuthenticationPrincipal AppUser user, @RequestParam("file") MultipartFile file)
			throws IOException {
		return new Uploaded(documents.upload(user.getId(), file));
	}

	@GetMapping("/{id}/file")
	public ResponseEntity<Resource> file(@AuthenticationPrincipal AppUser user, @PathVariable("id") UUID id) {
		DocumentService.StoredFile file = documents.file(user.getId(), id);
		return ResponseEntity.ok()
				.contentType(MediaType.APPLICATION_PDF)
				.header(HttpHeaders.CONTENT_DISPOSITION,
						ContentDisposition.inline().filename(file.filename(), StandardCharsets.UTF_8).build().toString())
				.body(new FileSystemResource(file.path()));
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void delete(@AuthenticationPrincipal AppUser user, @PathVariable("id") UUID id) throws IOException {
		documents.delete(user.getId(), id);
	}
}
