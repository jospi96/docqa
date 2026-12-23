package dev.docqa.map;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import dev.docqa.user.AppUser;

@RestController
@RequestMapping("/api/maps")
public class ConceptMapController {

	/** documentId null significa tutti i documenti. */
	public record MapRequest(UUID documentId, String topic) {
	}

	private final ConceptMapService maps;

	public ConceptMapController(ConceptMapService maps) {
		this.maps = maps;
	}

	@GetMapping
	public List<ConceptMapService.MapSummary> list(@AuthenticationPrincipal AppUser user) {
		return maps.list(user.getId());
	}

	@GetMapping("/{id}")
	public ConceptMapService.ConceptMap get(@AuthenticationPrincipal AppUser user, @PathVariable("id") long id) {
		return maps.get(user.getId(), id);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public ConceptMapService.ConceptMap create(@AuthenticationPrincipal AppUser user, @RequestBody MapRequest request) {
		return maps.create(user.getId(), request.documentId(), request.topic());
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void delete(@AuthenticationPrincipal AppUser user, @PathVariable("id") long id) {
		maps.delete(user.getId(), id);
	}
}
