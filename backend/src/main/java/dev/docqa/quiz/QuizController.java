package dev.docqa.quiz;

import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import dev.docqa.user.AppUser;

@RestController
@RequestMapping("/api/quiz")
public class QuizController {

	/** documentId null significa tutti i documenti. */
	public record NextRequest(UUID documentId) {
	}

	public record AnswerRequest(String answer) {
	}

	private final QuizService quiz;

	public QuizController(QuizService quiz) {
		this.quiz = quiz;
	}

	@PostMapping
	public QuizService.NextQuestion next(@AuthenticationPrincipal AppUser user, @RequestBody NextRequest request) {
		return quiz.next(user.getId(), request.documentId());
	}

	@PostMapping("/{questionId}/answer")
	public QuizService.Evaluation answer(@AuthenticationPrincipal AppUser user,
			@PathVariable("questionId") long questionId,
			@RequestBody AnswerRequest request) {
		return quiz.evaluate(user.getId(), questionId, request.answer());
	}
}
