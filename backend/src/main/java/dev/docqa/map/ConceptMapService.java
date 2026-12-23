package dev.docqa.map;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import dev.docqa.ai.EmbeddingService;
import dev.docqa.ai.OllamaClient;
import dev.docqa.ai.StructuredModel;
import dev.docqa.learning.ConceptKey;
import tools.jackson.databind.json.JsonMapper;

/** Mappe concettuali create su richiesta da un documento, da un argomento o da entrambi, e poi conservate. */
@Service
public class ConceptMapService {

	private static final int PASSAGES = 8;
	private static final int MAX_TOPIC_LENGTH = 200;

	private static final String PROMPT = """
			Crea una mappa concettuale per studiare, in italiano, basata SOLO sui passaggi forniti.
			- titolo: il tema centrale, da 1 a 5 parole.
			- collegamenti: da 8 a 16. Ognuno unisce due concetti brevi (da 1 a 4 parole) con una relazione
			  (un verbo o una breve locuzione).
			Parti dal titolo: i primi collegamenti hanno "da" uguale al titolo e portano ai temi principali;
			gli altri partono da un tema principale e portano ai dettagli.
			Per lo stesso concetto usa sempre lo stesso nome.
			""";

	private static final Map<String, Object> SCHEMA = StructuredModel.object(Map.of(
			"titolo", StructuredModel.text(),
			"collegamenti", StructuredModel.array(StructuredModel.object(Map.of(
					"da", StructuredModel.text(),
					"relazione", StructuredModel.text(),
					"a", StructuredModel.text())), 16)));

	record GeneratedMap(String titolo, List<MapBuilder.Link> collegamenti) {
	}

	public record MapNode(String id, String name) {
	}

	public record MapEdge(String source, String target, String label) {
	}

	public record MapContent(List<MapNode> nodes, List<MapEdge> edges) {
	}

	public record MapSummary(long id, String title, Instant createdAt) {
	}

	public record ConceptMap(long id, String title, MapContent content) {
	}

	private record StoredMap(String title, String content) {
	}

	private final JdbcTemplate jdbc;
	private final OllamaClient ollama;
	private final StructuredModel model;
	private final JsonMapper json;

	public ConceptMapService(JdbcTemplate jdbc, OllamaClient ollama, StructuredModel model, JsonMapper json) {
		this.jdbc = jdbc;
		this.ollama = ollama;
		this.model = model;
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

	public ConceptMap create(long ownerId, UUID documentId, String topic) {
		boolean hasTopic = topic != null && !topic.isBlank();
		if (documentId == null && !hasTopic) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Scegli un documento oppure scrivi un argomento");
		}
		if (hasTopic && topic.length() > MAX_TOPIC_LENGTH) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "L'argomento è troppo lungo");
		}
		List<String> passages = hasTopic
				? passagesAbout(ownerId, documentId, topic.trim())
				: passagesAcross(ownerId, documentId);
		if (passages.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"Non ci sono ancora passaggi da usare: aspetta la fine dell'indicizzazione");
		}

		String prompt = (hasTopic ? "Argomento della mappa: " + topic.trim() + "\n\n" : "")
				+ "Passaggi:\n" + String.join("\n\n", passages);
		GeneratedMap generated = model.generate(PROMPT, prompt, SCHEMA, 0.2, GeneratedMap.class);
		if (ConceptKey.of(generated.titolo()).isEmpty() || generated.collegamenti() == null
				|| generated.collegamenti().isEmpty()) {
			throw StructuredModel.invalidOutput();
		}
		String title = generated.titolo().trim();
		MapContent content = MapBuilder.build(title, generated.collegamenti());
		Long id = jdbc.queryForObject(
				"INSERT INTO concept_map (owner_id, document_id, title, content) VALUES (?, ?::uuid, ?, ?) RETURNING id",
				Long.class, ownerId, documentId, title, json.writeValueAsString(content));
		return new ConceptMap(id, title, content);
	}

	private List<String> passagesAbout(long ownerId, UUID documentId, String topic) {
		String vector = EmbeddingService.toPgVector(ollama.embed(List.of(topic)).get(0));
		return jdbc.queryForList("""
				SELECT c.content FROM chunk c JOIN document d ON d.id = c.document_id
				WHERE d.owner_id = ? AND (?::uuid IS NULL OR d.id = ?::uuid) AND c.embedding IS NOT NULL
				ORDER BY c.embedding <=> ?::vector
				LIMIT ?
				""", String.class, ownerId, documentId, documentId, vector, PASSAGES);
	}

	/** Un passaggio per ognuna di otto parti uguali del documento: un libro intero non entra nel modello. */
	private List<String> passagesAcross(long ownerId, UUID documentId) {
		return jdbc.queryForList("""
				SELECT content FROM (
				    SELECT DISTINCT ON (part) part, content FROM (
				        SELECT c.id, c.content, ntile(?) OVER (ORDER BY c.id) AS part
				        FROM chunk c JOIN document d ON d.id = c.document_id
				        WHERE d.owner_id = ? AND d.id = ?) parts
				    ORDER BY part, length(content) DESC, id) chosen
				ORDER BY part
				""", String.class, PASSAGES, ownerId, documentId);
	}

	private static ResponseStatusException notFound() {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, "Mappa non trovata");
	}
}
