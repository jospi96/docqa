package dev.docqa.qa;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import dev.docqa.ai.EmbeddingService;
import dev.docqa.ai.OllamaClient;

/**
 * Risponde a una domanda: recupera i blocchi più simili (RAG) da uno o da tutti i documenti dell'utente
 * e chiede al modello una risposta basata solo su quei passaggi.
 */
@Service
public class QuestionService {

	private static final int TOP_K = 5;

	private static final String SYSTEM_PROMPT = """
			Rispondi in italiano usando SOLO le informazioni contenute nei passaggi forniti.
			Ogni passaggio inizia con il documento e la pagina tra parentesi quadre: dopo ogni informazione cita
			la fonte allo stesso modo, per esempio [appunti.pdf, pagina 3].
			Se la risposta non è nei passaggi, scrivi esattamente: "Non trovo questa informazione nei documenti."
			""";

	public record Source(UUID documentId, String filename, int page, String excerpt) {
	}

	public record Answer(String answer, List<Source> sources) {
	}

	private final JdbcTemplate jdbc;
	private final OllamaClient ollama;

	public QuestionService(JdbcTemplate jdbc, OllamaClient ollama) {
		this.jdbc = jdbc;
		this.ollama = ollama;
	}

	/** @param documentId null per cercare in tutti i documenti dell'utente */
	public Answer ask(long ownerId, UUID documentId, String question) {
		String vector = EmbeddingService.toPgVector(ollama.embed(List.of(question)).get(0));
		List<Source> sources = jdbc.query("""
				SELECT d.id, d.filename, c.page, c.content
				FROM chunk c JOIN document d ON d.id = c.document_id
				WHERE d.owner_id = ? AND (?::uuid IS NULL OR d.id = ?::uuid) AND c.embedding IS NOT NULL
				ORDER BY c.embedding <=> ?::vector
				LIMIT ?
				""",
				(rs, rowNum) -> new Source(rs.getObject("id", UUID.class), rs.getString("filename"), rs.getInt("page"),
						rs.getString("content")),
				ownerId, documentId, documentId, vector, TOP_K);
		if (sources.isEmpty()) {
			return new Answer("Non ci sono ancora passaggi indicizzati: riprova tra poco.", List.of());
		}

		StringBuilder prompt = new StringBuilder("Passaggi:\n");
		for (Source source : sources) {
			prompt.append('[').append(source.filename()).append(", pagina ").append(source.page()).append("] ")
					.append(source.excerpt()).append("\n\n");
		}
		prompt.append("Domanda: ").append(question);
		return new Answer(ollama.chat(SYSTEM_PROMPT, prompt.toString()).trim(), sources);
	}
}
