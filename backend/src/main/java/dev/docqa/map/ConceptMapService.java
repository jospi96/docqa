package dev.docqa.map;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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

	private static final int MIN_LINKS = 3;
	private static final int MAX_NAME_WORDS = 5;
	private static final int MAX_TEXT_LENGTH = 40;

	private static final String PROMPT = """
			Crea una mappa concettuale per studiare, in italiano, basata SOLO sui passaggi forniti.
			- titolo: il tema centrale, da 1 a 4 parole.
			- rami: da 3 a 6 temi principali, collegati al titolo.
			- dettagli: da 1 a 4 per ogni ramo, collegati al concetto del ramo.
			"concetto" è sempre un nome, da 1 a 4 parole, mai una frase e mai un verbo.
			"legame" è il verbo o la breve locuzione che unisce i due concetti.
			Letti di seguito, concetto di partenza, legame e concetto di arrivo formano una frase vera secondo i passaggi.

			Esempio di forma, su un altro argomento:
			{"titolo":"Vulcano","rami":[
			{"legame":"erutta","concetto":"Lava","dettagli":[{"legame":"deriva dal","concetto":"Magma"},{"legame":"si raffredda in","concetto":"Basalto"}]},
			{"legame":"può essere","concetto":"Vulcano a scudo","dettagli":[{"legame":"ha","concetto":"Pendii dolci"}]}]}
			""";

	private static final Map<String, Object> SCHEMA = StructuredModel.object(
			StructuredModel.field("titolo", StructuredModel.text()),
			StructuredModel.field("rami", StructuredModel.array(StructuredModel.object(
					StructuredModel.field("legame", StructuredModel.text()),
					StructuredModel.field("concetto", StructuredModel.text()),
					StructuredModel.field("dettagli", StructuredModel.array(StructuredModel.object(
							StructuredModel.field("legame", StructuredModel.text()),
							StructuredModel.field("concetto", StructuredModel.text())), 4))), 6)));

	record Detail(String legame, String concetto) {
	}

	record Branch(String legame, String concetto, List<Detail> dettagli) {
	}

	record GeneratedMap(String titolo, List<Branch> rami) {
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
		String title = hasTopic ? capitalize(topic.trim()) : generated.titolo();
		if (ConceptKey.of(title).isEmpty()) {
			throw StructuredModel.invalidOutput();
		}
		List<MapBuilder.Link> links = links(title, generated.rami());
		if (links.size() < MIN_LINKS) {
			throw StructuredModel.invalidOutput();
		}
		title = title.trim();
		MapContent content = MapBuilder.build(title, links);
		Long id = jdbc.queryForObject(
				"INSERT INTO concept_map (owner_id, document_id, title, content) VALUES (?, ?::uuid, ?, ?) RETURNING id",
				Long.class, ownerId, documentId, title, json.writeValueAsString(content));
		return new ConceptMap(id, title, content);
	}

	/** Scarta i riquadri con frasi intere: un modello piccolo a volte li produce lo stesso. */
	static List<MapBuilder.Link> links(String title, List<Branch> branches) {
		List<MapBuilder.Link> links = new ArrayList<>();
		for (Branch branch : branches == null ? List.<Branch>of() : branches) {
			if (!isName(branch.concetto())) {
				continue;
			}
			links.add(new MapBuilder.Link(title, label(branch.legame()), branch.concetto()));
			for (Detail detail : branch.dettagli() == null ? List.<Detail>of() : branch.dettagli()) {
				if (isName(detail.concetto())) {
					links.add(new MapBuilder.Link(branch.concetto(), label(detail.legame()), detail.concetto()));
				}
			}
		}
		return links;
	}

	private static boolean isName(String text) {
		return text != null && !text.isBlank() && text.length() <= MAX_TEXT_LENGTH
				&& text.trim().split("\\s+").length <= MAX_NAME_WORDS;
	}

	private static String label(String text) {
		return text == null || text.length() > MAX_TEXT_LENGTH ? "" : text;
	}

	private static String capitalize(String text) {
		return text.substring(0, 1).toUpperCase(Locale.ITALIAN) + text.substring(1);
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
