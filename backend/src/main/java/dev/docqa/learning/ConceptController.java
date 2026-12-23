package dev.docqa.learning;

import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import dev.docqa.user.AppUser;

@RestController
@RequestMapping("/api/concepts")
public class ConceptController {

	private final ConceptService concepts;

	public ConceptController(ConceptService concepts) {
		this.concepts = concepts;
	}

	@GetMapping
	public ConceptService.Graph graph(@AuthenticationPrincipal AppUser user,
			@RequestParam(name = "documentId", required = false) UUID documentId) {
		return concepts.graph(user.getId(), documentId);
	}

	@GetMapping("/{id}")
	public ConceptService.ConceptDetail detail(@AuthenticationPrincipal AppUser user, @PathVariable("id") long id) {
		return concepts.detail(user.getId(), id);
	}
}
