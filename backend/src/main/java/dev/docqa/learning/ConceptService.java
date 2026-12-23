package dev.docqa.learning;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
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

	private static final int CHUNKS_PER_PASSAGE = 3;
	private static final int MAX_ATTEMPTS = 2;
	private static final int MAX_NAME_LENGTH = 60;
	private static final int MAX_NODES = 60;
	private static final int MIN_SEARCHABLE_LENGTH = 3;

	private static final String PROMPT = """
			Estrai i concetti chiave da un passaggio di studio, in italiano.
			- concetti: da 4 a 8, i termini che uno studente deve conoscere. "nome" è un nome al singolare, da 1 a 3
			  parole, senza articolo; "spiegazione" è una frase basata sul passaggio.
			- relazioni: da 3 a 8, uniscono due concetti dell'elenco. "da" e "a" sono nomi identici a quelli dell'elenco,
			  "relazione" è un verbo o una breve locuzione. Letti di seguito formano una frase vera secondo il passaggio.
			Usa solo informazioni presenti nel passaggio. Ignora intestazioni, numeri di pagina e note grafiche.

			Esempio di forma, su un altro argomento:
			{"concetti":[{"nome":"magma","spiegazione":"Roccia fusa che si trova sotto la superficie terrestre."},
			{"nome":"lava","spiegazione":"Magma arrivato in superficie."},{"nome":"basalto","spiegazione":"Roccia formata dalla lava raffreddata."}],
			"relazioni":[{"da":"lava","relazione":"deriva dal","a":"magma"},{"da":"lava","relazione":"raffreddandosi forma il","a":"basalto"}]}
			""";

	private static final Map<String, Object> SCHEMA = StructuredModel.object(
			StructuredModel.field("concetti", StructuredModel.array(StructuredModel.object(
					StructuredModel.field("nome", StructuredModel.text()),
					StructuredModel.field("spiegazione", StructuredModel.text())), 8)),
			StructuredModel.field("relazioni", StructuredModel.array(StructuredModel.object(
					StructuredModel.field("da", StructuredModel.text()),
					StructuredModel.field("relazione", StructuredModel.text()),
					StructuredModel.field("a", StructuredModel.text())), 8)));

	record ExtractedConcept(String nome, String spiegazione) {
	}

	record ExtractedRelation(String da, String relazione, String a) {
	}

	record Extraction(List<ExtractedConcept> concetti, List<ExtractedRelation> relazioni) {
	}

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
				LIMIT ?
				""",
				(rs, rowNum) -> new ChunkRow(rs.getLong("id"), rs.getLong("owner_id"), rs.getString("content")),
				CHUNKS_PER_PASSAGE);
		if (chunks.isEmpty()) {
			return false;
		}
		try {
			String passage = chunks.stream().map(ChunkRow::content).collect(Collectors.joining("\n"));
			Extraction extraction = model.generate(PROMPT, "Passaggio:\n" + passage, SCHEMA, 0, Extraction.class);
			transaction.executeWithoutResult(status -> store(chunks, extraction));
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

	private void store(List<ChunkRow> chunks, Extraction extraction) {
		long ownerId = chunks.get(0).ownerId();
		Map<String, Long> ids = new HashMap<>();
		Map<String, Long> chunkOf = new HashMap<>();
		for (ExtractedConcept concept : orEmpty(extraction.concetti())) {
			String key = ConceptKey.of(concept.nome());
			if (key.length() < 2 || concept.nome().length() > MAX_NAME_LENGTH || ids.containsKey(key)) {
				continue;
			}
			Long id = jdbc.queryForObject("""
					INSERT INTO concept (owner_id, concept_key, name, description) VALUES (?, ?, ?, ?)
					ON CONFLICT (owner_id, concept_key) DO UPDATE SET name = concept.name
					RETURNING id
					""", Long.class, ownerId, key, concept.nome().trim(),
					concept.spiegazione() == null ? "" : concept.spiegazione().trim());
			long chunkId = chunkContaining(chunks, concept.nome());
			jdbc.update("INSERT INTO concept_mention (concept_id, chunk_id) VALUES (?, ?) ON CONFLICT DO NOTHING",
					id, chunkId);
			ids.put(key, id);
			chunkOf.put(key, chunkId);
		}
		for (ExtractedRelation relation : orEmpty(extraction.relazioni())) {
			String from = ConceptKey.of(relation.da());
			String to = ConceptKey.of(relation.a());
			if (ids.containsKey(from) && ids.containsKey(to) && !from.equals(to) && relation.relazione() != null) {
				jdbc.update("INSERT INTO concept_relation (source_id, target_id, chunk_id, label) VALUES (?, ?, ?, ?)",
						ids.get(from), ids.get(to), chunkOf.get(from), relation.relazione().trim());
			}
		}
		linkMentions(ownerId, ids.keySet(), chunks);
		for (ChunkRow chunk : chunks) {
			jdbc.update("UPDATE chunk SET learned_at = now() WHERE id = ?", chunk.id());
		}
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
			String text = " " + ConceptKey.words(chunk.content()) + " ";
			for (String key : newChunkIds.contains(chunk.id()) ? known.keySet() : newKeys) {
				if (key.length() >= MIN_SEARCHABLE_LENGTH && text.contains(" " + key + " ")) {
					jdbc.update("INSERT INTO concept_mention (concept_id, chunk_id) VALUES (?, ?) ON CONFLICT DO NOTHING",
							known.get(key), chunk.id());
				}
			}
		}
	}

	/** Il blocco in cui il nome compare davvero, per rimandare alla pagina giusta. */
	private static long chunkContaining(List<ChunkRow> chunks, String name) {
		String wanted = name.trim().toLowerCase(Locale.ITALIAN);
		return chunks.stream()
				.filter(c -> c.content().toLowerCase(Locale.ITALIAN).contains(wanted))
				.findFirst().orElse(chunks.get(0)).id();
	}

	/** @param documentId null per l'intera rete dell'utente */
	public Graph graph(long ownerId, UUID documentId) {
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
		List<Node> shown = nodes.stream().limit(MAX_NODES).toList();
		Set<Long> shownIds = shown.stream().map(Node::id).collect(Collectors.toSet());

		List<Edge> edges = jdbc.query("""
				SELECT r.source_id, r.target_id, min(r.label) AS label
				FROM concept_relation r JOIN concept k ON k.id = r.source_id JOIN chunk c ON c.id = r.chunk_id
				WHERE k.owner_id = ? AND (?::uuid IS NULL OR c.document_id = ?::uuid)
				GROUP BY r.source_id, r.target_id
				""",
				(rs, rowNum) -> new Edge(rs.getLong("source_id"), rs.getLong("target_id"), rs.getString("label")),
				ownerId, documentId, documentId).stream()
				.filter(e -> shownIds.contains(e.source()) && shownIds.contains(e.target()))
				.toList();
		return new Graph(shown, edges, nodes.size());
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

	private static <T> List<T> orEmpty(List<T> list) {
		return list == null ? List.of() : list;
	}
}
