package dev.docqa.learning;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import dev.docqa.ai.StructuredModel;

/**
 * Rete dei concetti di un utente. Lo stesso concetto trovato in due PDF diventa un nodo solo, che li collega.
 */
@Service
public class ConceptService {

	private static final Logger log = LoggerFactory.getLogger(ConceptService.class);

	private static final int MAX_ATTEMPTS = 2;
	private static final int MAX_NODES = 60;
	private static final int MIN_SEARCHABLE_LENGTH = 3;

	public record Node(long id, String name, int mentions, int documents) {
	}

	public record Edge(long source, long target, String label) {
	}

	/** totalConcepts può superare i nodi restituiti: si mostrano solo i più citati. */
	public record Graph(List<Node> nodes, List<Edge> edges, int totalConcepts) {
	}

	public record Mention(UUID documentId, String filename, int page) {
	}

	public record ConceptDetail(String name, String description, List<Mention> mentions) {
	}

	private record ChunkRow(long id, long ownerId, String content) {
	}

	private final JdbcTemplate jdbc;
	private final StructuredModel model;
	private final TransactionTemplate transaction;

	public ConceptService(JdbcTemplate jdbc, StructuredModel model, TransactionTemplate transaction) {
		this.jdbc = jdbc;
		this.model = model;
		this.transaction = transaction;
	}

	/**
	 * Estrae i concetti dal prossimo passaggio non ancora studiato, partendo dai documenti più corti.
	 *
	 * @return false se non c'era nulla da studiare
	 */
	public boolean learnNextPassage() {
		List<ChunkRow> chunks = jdbc.query("""
				SELECT c.id, d.owner_id, c.content
				FROM chunk c JOIN document d ON d.id = c.document_id
				WHERE c.learned_at IS NULL AND c.document_id = (
				    SELECT d2.id FROM document d2 JOIN chunk c2 ON c2.document_id = d2.id
				    WHERE d2.owner_id IS NOT NULL AND c2.learned_at IS NULL
				    ORDER BY d2.pages, d2.created_at, d2.id
				    LIMIT 1)
				ORDER BY c.id
				LIMIT 1
				""",
				(rs, rowNum) -> new ChunkRow(rs.getLong("id"), rs.getLong("owner_id"), rs.getString("content")));
		if (chunks.isEmpty()) {
			return false;
		}
		try {
			String passage = chunks.get(0).content();
			Facts.Extraction extraction = model.generate(Facts.PROMPT, Facts.EXAMPLE, "Passaggio:\n" + passage,
					Facts.SCHEMA, 0, Facts.Extraction.class);
			transaction.executeWithoutResult(status -> store(chunks, Facts.supported(extraction, passage)));
		} catch (RestClientException e) {
			throw e;
		} catch (RuntimeException e) {
			// Risposta inutilizzabile o PDF eliminato nel frattempo: dopo due tentativi si passa oltre
			log.warn("Passaggio non studiato (blocco {}): {}", chunks.get(0).id(), e.getMessage());
			for (ChunkRow chunk : chunks) {
				jdbc.update("""
						UPDATE chunk SET learn_attempts = learn_attempts + 1,
						    learned_at = CASE WHEN learn_attempts + 1 >= ? THEN now() END
						WHERE id = ?
						""", MAX_ATTEMPTS, chunk.id());
			}
		}
		return true;
	}

	private void store(List<ChunkRow> chunks, List<Facts.Fact> facts) {
		ChunkRow chunk = chunks.get(0);
		Map<String, Long> ids = new HashMap<>();
		for (Facts.Fact fact : facts) {
			long source = saveConcept(chunk, fact.soggetto(), ids);
			long target = saveConcept(chunk, fact.oggetto(), ids);
			jdbc.update("INSERT INTO concept_relation (source_id, target_id, chunk_id, label) VALUES (?, ?, ?, ?)",
					source, target, chunk.id(), fact.verbo());
		}
		linkMentions(chunk.ownerId(), ids.keySet(), chunks);
		jdbc.update("UPDATE chunk SET learned_at = now() WHERE id = ?", chunk.id());
	}

	private long saveConcept(ChunkRow chunk, String name, Map<String, Long> ids) {
		return ids.computeIfAbsent(ConceptKey.of(name), key -> {
			Long id = jdbc.queryForObject("""
					INSERT INTO concept (owner_id, concept_key, name, description) VALUES (?, ?, ?, ?)
					ON CONFLICT (owner_id, concept_key) DO UPDATE SET name = concept.name,
					    description = CASE WHEN concept.description = '' THEN excluded.description ELSE concept.description END
					RETURNING id
					""", Long.class, chunk.ownerId(), key, name, Facts.explain(name, chunk.content()));
			jdbc.update("INSERT INTO concept_mention (concept_id, chunk_id) VALUES (?, ?) ON CONFLICT DO NOTHING",
					id, chunk.id());
			return id;
		});
	}

	/**
	 * Il modello segnala un concetto solo dove gli sembra importante. Qui si cerca il nome nel testo: i concetti
	 * nuovi in tutti i documenti dell'utente e quelli già noti nei blocchi appena studiati. Così si collegano i PDF.
	 */
	private void linkMentions(long ownerId, Set<String> newKeys, List<ChunkRow> newChunks) {
		Map<String, Long> known = new HashMap<>();
		jdbc.query("SELECT id, concept_key FROM concept WHERE owner_id = ?",
				(rs, rowNum) -> known.put(rs.getString("concept_key"), rs.getLong("id")), ownerId);
		Set<Long> newChunkIds = newChunks.stream().map(ChunkRow::id).collect(Collectors.toSet());
		List<ChunkRow> all = jdbc.query("""
				SELECT c.id, d.owner_id, c.content FROM chunk c JOIN document d ON d.id = c.document_id
				WHERE d.owner_id = ?
				""",
				(rs, rowNum) -> new ChunkRow(rs.getLong("id"), rs.getLong("owner_id"), rs.getString("content")), ownerId);
		for (ChunkRow chunk : all) {
			String text = " " + ConceptKey.ofText(chunk.content()) + " ";
			for (String key : newChunkIds.contains(chunk.id()) ? known.keySet() : newKeys) {
				if (key.length() >= MIN_SEARCHABLE_LENGTH && text.contains(" " + key + " ")) {
					jdbc.update("INSERT INTO concept_mention (concept_id, chunk_id) VALUES (?, ?) ON CONFLICT DO NOTHING",
							known.get(key), chunk.id());
				}
			}
		}
	}

	/**
	 * I concetti più importanti, in numero adatto a uno schema leggibile.
	 *
	 * @param documentId null per l'intera rete dell'utente
	 */
	public Graph graph(long ownerId, UUID documentId) {
		Graph full = fullGraph(ownerId, documentId);
		List<Node> shown = full.nodes().stream().limit(MAX_NODES).toList();
		Set<Long> ids = shown.stream().map(Node::id).collect(Collectors.toSet());
		List<Edge> edges = full.edges().stream()
				.filter(e -> ids.contains(e.source()) && ids.contains(e.target())).toList();
		return new Graph(shown, edges, full.totalConcepts());
	}

	/** Tutti i concetti, dal più importante, con i loro collegamenti. */
	public Graph fullGraph(long ownerId, UUID documentId) {
		List<Node> nodes = jdbc.query("""
				SELECT k.id, k.name, count(*) AS mentions, count(DISTINCT c.document_id) AS documents
				FROM concept k JOIN concept_mention m ON m.concept_id = k.id JOIN chunk c ON c.id = m.chunk_id
				WHERE k.owner_id = ? AND (?::uuid IS NULL OR c.document_id = ?::uuid)
				GROUP BY k.id
				ORDER BY documents DESC, mentions DESC, k.id
				""",
				(rs, rowNum) -> new Node(rs.getLong("id"), rs.getString("name"), rs.getInt("mentions"),
						rs.getInt("documents")),
				ownerId, documentId, documentId);

		List<Edge> edges = jdbc.query("""
				SELECT r.source_id, r.target_id, min(r.label) AS label
				FROM concept_relation r JOIN concept k ON k.id = r.source_id JOIN chunk c ON c.id = r.chunk_id
				WHERE k.owner_id = ? AND (?::uuid IS NULL OR c.document_id = ?::uuid)
				GROUP BY r.source_id, r.target_id
				ORDER BY count(*) DESC, min(r.id)
				""",
				(rs, rowNum) -> new Edge(rs.getLong("source_id"), rs.getLong("target_id"), rs.getString("label")),
				ownerId, documentId, documentId);
		return new Graph(nodes, edges, nodes.size());
	}

	/**
	 * I soggetti di cui parlano i passaggi che citano un concetto, a partire da quelli in cui è più presente.
	 * Servono quando il testo sottintende il collegamento: "La fotosintesi... La clorofilla assorbe la luce".
	 */
	public List<Long> relatedSubjects(long ownerId, UUID documentId, long conceptId) {
		record Subject(long id, String key, String content) {
		}
		List<Subject> subjects = jdbc.query("""
				SELECT r.source_id, k.concept_key, c.content
				FROM concept_mention m JOIN concept k ON k.id = m.concept_id
				    JOIN chunk c ON c.id = m.chunk_id JOIN concept_relation r ON r.chunk_id = c.id
				WHERE k.id = ? AND k.owner_id = ? AND (?::uuid IS NULL OR c.document_id = ?::uuid)
				ORDER BY r.id
				""",
				(rs, rowNum) -> new Subject(rs.getLong("source_id"), rs.getString("concept_key"), rs.getString("content")),
				conceptId, ownerId, documentId, documentId);
		Map<Long, Integer> weights = new LinkedHashMap<>();
		for (Subject subject : subjects) {
			String text = " " + ConceptKey.ofText(subject.content()) + " ";
			weights.merge(subject.id(), text.split(" " + subject.key() + " ", -1).length - 1, Integer::sum);
		}
		weights.remove(conceptId);
		return weights.entrySet().stream()
				.sorted(Map.Entry.<Long, Integer>comparingByValue().reversed())
				.map(Map.Entry::getKey).toList();
	}

	public ConceptDetail detail(long ownerId, long conceptId) {
		List<Mention> mentions = jdbc.query("""
				SELECT DISTINCT d.id, d.filename, c.page
				FROM concept_mention m JOIN concept k ON k.id = m.concept_id
				    JOIN chunk c ON c.id = m.chunk_id JOIN document d ON d.id = c.document_id
				WHERE k.id = ? AND k.owner_id = ?
				ORDER BY d.filename, c.page
				LIMIT 30
				""",
				(rs, rowNum) -> new Mention(rs.getObject("id", UUID.class), rs.getString("filename"), rs.getInt("page")),
				conceptId, ownerId);
		return jdbc.query("SELECT name, description FROM concept WHERE id = ? AND owner_id = ?",
				(rs, rowNum) -> new ConceptDetail(rs.getString("name"), rs.getString("description"), mentions),
				conceptId, ownerId).stream().findFirst()
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Concetto non trovato"));
	}
}
