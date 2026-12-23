package dev.docqa.qa;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import dev.docqa.user.AppUser;

@RestController
@RequestMapping("/api/questions")
public class QuestionController {

	/** documentId null significa tutti i documenti. */
	public record QuestionRequest(UUID documentId, String question) {
	}

	private final QuestionService questions;

	public QuestionController(QuestionService questions) {
		this.questions = questions;
	}

	@PostMapping
	public QuestionService.Answer ask(@AuthenticationPrincipal AppUser user, @RequestBody QuestionRequest request) {
		if (request.question() == null || request.question().isBlank()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Scrivi una domanda");
		}
		return questions.ask(user.getId(), request.documentId(), request.question().trim());
	}
}
