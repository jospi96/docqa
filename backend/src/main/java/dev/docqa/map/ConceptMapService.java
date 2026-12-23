package dev.docqa.map;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import dev.docqa.learning.ConceptKey;
import dev.docqa.learning.ConceptService;
import dev.docqa.learning.ConceptService.Edge;
import dev.docqa.learning.ConceptService.Node;
import tools.jackson.databind.json.JsonMapper;

/**
 * Mappe concettuali di un documento o di un argomento. Nascono dai concetti già estratti durante lo studio, senza
 * interrogare il modello: sono immediate e contengono solo fatti trovati nei PDF.
 */
@Service
public class ConceptMapService {

	private static final int MAX_TOPIC_LENGTH = 200;
	private static final int SUGGESTIONS = 5;

	public record MapNode(String id, String name) {
	}

	public record MapEdge(String source, String target, String label) {
	}

	/** Il primo nodo è il centro della mappa. */
	public record MapContent(List<MapNode> nodes, List<MapEdge> edges) {
	}

	public record MapSummary(long id, String title, Instant createdAt) {
	}

	public record ConceptMap(long id, String title, MapContent content) {
	}

	private record StoredMap(String title, String content) {
	}

	private final JdbcTemplate jdbc;
	private final ConceptService concepts;
	private final JsonMapper json;

	public ConceptMapService(JdbcTemplate jdbc, ConceptService concepts, JsonMapper json) {
		this.jdbc = jdbc;
		this.concepts = concepts;
		this.json = json;
	}

	public List<MapSummary> list(long ownerId) {
		return jdbc.query("SELECT id, title, created_at FROM concept_map WHERE owner_id = ? ORDER BY id DESC",
				(rs, rowNum) -> new MapSummary(rs.getLong("id"), rs.getString("title"),
						rs.getTimestamp("created_at").toInstant()),
				ownerId);
	}

	public ConceptMap get(long ownerId, long id) {
		StoredMap stored = jdbc.query("SELECT title, content FROM concept_map WHERE id = ? AND owner_id = ?",
				(rs, rowNum) -> new StoredMap(rs.getString("title"), rs.getString("content")),
				id, ownerId).stream().findFirst().orElseThrow(ConceptMapService::notFound);
		return new ConceptMap(id, stored.title(), json.readValue(stored.content(), MapContent.class));
	}

	public void delete(long ownerId, long id) {
		if (jdbc.update("DELETE FROM concept_map WHERE id = ? AND owner_id = ?", id, ownerId) == 0) {
			throw notFound();
		}
	}

	/** @param documentId null per usare tutti i documenti, ma allora serve un argomento */
	public ConceptMap create(long ownerId, UUID documentId, String topic) {
		boolean hasTopic = topic != null && !topic.isBlank();
		if (documentId == null && !hasTopic) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Scegli un documento oppure scrivi un argomento");
		}
		if (hasTopic && topic.length() > MAX_TOPIC_LENGTH) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "L'argomento è troppo lungo");
		}
		ConceptService.Graph graph = concepts.fullGraph(ownerId, documentId);
		if (graph.edges().isEmpty()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"Non ho ancora imparato concetti da mettere nella mappa: aspetta che lo studio del PDF vada avanti");
		}
		Map<Long, String> names = graph.nodes().stream().collect(Collectors.toMap(Node::id, Node::name));

		MapContent content;
		if (hasTopic) {
			long concept = findConcept(graph, topic).id();
			content = MapPlanner.around(concept, names, graph.edges(),
					concepts.relatedSubjects(ownerId, documentId, concept));
		} else {
			String filename = jdbc.queryForObject("SELECT filename FROM document WHERE id = ?", String.class, documentId);
			content = MapPlanner.ofDocument(filename.replaceFirst("(?i)\\.pdf$", ""), names, graph.edges());
		}
		String title = content.nodes().get(0).name();
		Long id = jdbc.queryForObject(
				"INSERT INTO concept_map (owner_id, document_id, title, content) VALUES (?, ?::uuid, ?, ?) RETURNING id",
				Long.class, ownerId, documentId, title, json.writeValueAsString(content));
		return new ConceptMap(id, title, content);
	}

	/** Il concetto con quel nome o, se manca, il più citato tra quelli che lo contengono. */
	private static Node findConcept(ConceptService.Graph graph, String topic) {
		String key = ConceptKey.of(topic);
		List<Node> linked = graph.nodes().stream()
				.filter(n -> graph.edges().stream().anyMatch(e -> e.source() == n.id() || e.target() == n.id()))
				.toList();
		return linked.stream()
				.filter(n -> related(ConceptKey.of(n.name()), key))
				.min(Comparator.comparing((Node n) -> !ConceptKey.of(n.name()).equals(key))
						.thenComparing(Comparator.comparingInt(Node::mentions).reversed()))
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
						"Non trovo questo argomento tra i concetti imparati. Prova con: " + linked.stream()
								.limit(SUGGESTIONS).map(Node::name).collect(Collectors.joining(", "))));
	}

	private static boolean related(String name, String topic) {
		return !topic.isEmpty() && ((" " + name + " ").contains(" " + topic + " ")
				|| (" " + topic + " ").contains(" " + name + " "));
	}

	private static ResponseStatusException notFound() {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, "Mappa non trovata");
	}
}
