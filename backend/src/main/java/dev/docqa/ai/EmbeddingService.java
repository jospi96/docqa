package dev.docqa.ai;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Calcola gli embedding dei blocchi e li salva nella colonna vector.
 */
@Service
public class EmbeddingService {

	private static final int BATCH_SIZE = 16;

	private record ChunkRow(long id, String content) {
	}

	private final JdbcTemplate jdbc;
	private final OllamaClient ollama;

	public EmbeddingService(JdbcTemplate jdbc, OllamaClient ollama) {
		this.jdbc = jdbc;
		this.ollama = ollama;
	}

	/**
	 * Indicizza il prossimo gruppo di blocchi, partendo dai documenti più corti.
	 *
	 * @return false se non c'era nulla da fare
	 */
	public boolean embedNextBatch() {
		List<ChunkRow> batch = jdbc.query("""
				SELECT c.id, c.content FROM chunk c JOIN document d ON d.id = c.document_id
				WHERE c.embedding IS NULL
				ORDER BY d.pages, d.created_at, c.id
				LIMIT ?
				""",
				(rs, rowNum) -> new ChunkRow(rs.getLong("id"), rs.getString("content")),
				BATCH_SIZE);
		if (batch.isEmpty()) {
			return false;
		}
		List<List<Double>> vectors = ollama.embed(batch.stream().map(ChunkRow::content).toList());
		for (int i = 0; i < batch.size(); i++) {
			jdbc.update("UPDATE chunk SET embedding = ?::vector WHERE id = ?",
					toPgVector(vectors.get(i)), batch.get(i).id());
		}
		return true;
	}

	/** Formato testuale accettato da pgvector, per esempio [0.1,-0.2,0.3]. */
	public static String toPgVector(List<Double> values) {
		return values.stream()
				.map(String::valueOf)
				.collect(Collectors.joining(",", "[", "]"));
	}
}
