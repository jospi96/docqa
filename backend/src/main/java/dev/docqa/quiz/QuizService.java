package dev.docqa.quiz;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import dev.docqa.ai.StructuredModel;
import dev.docqa.learning.ConceptKey;

/**
 * Modalità "Interrogami": ricava una domanda da un passaggio del documento e valuta la risposta dell'utente.
 */
@Service
public class QuizService {

	/** Sotto questa lunghezza un blocco (di solito la coda di una pagina) dice troppo poco per una domanda. */
	private static final int MIN_USEFUL_LENGTH = 200;

	private static final String QUESTION_PROMPT = """
			Sei un insegnante che interroga uno studente in italiano.
			Dal passaggio fornito ricava UNA domanda su un concetto importante.
			Regole:
			- la risposta deve trovarsi nel passaggio;
			- la domanda è sull'argomento, non sul passaggio, e deve capirsi da sola;
			- la domanda è precisa e ha una sola risposta corretta;
			- la risposta attesa è breve, una o due frasi.
			""";

	private static final String EVALUATION_PROMPT = """
			Sei un insegnante che valuta la risposta di uno studente, in italiano.
			Confronta la risposta con la risposta attesa e con il passaggio. Conta il significato, non le parole usate.
			Verdetto:
			- CORRETTA: contiene i concetti essenziali;
			- PARZIALE: è giusta ma manca qualcosa di importante;
			- SBAGLIATA: è errata o non risponde alla domanda.
			Nel commento, in una o due frasi rivolte allo studente, spiega che cosa va bene e che cosa manca.
			""";

	private static final Map<String, Object> QUESTION_SCHEMA = StructuredModel.object(
			StructuredModel.field("domanda", StructuredModel.text()),
			StructuredModel.field("risposta", StructuredModel.text()));

	private static final Map<String, Object> EVALUATION_SCHEMA = StructuredModel.object(
			StructuredModel.field("commento", StructuredModel.text()),
			StructuredModel.field("verdetto",
					Map.of("type", "string", "enum", List.of("CORRETTA", "PARZIALE", "SBAGLIATA"))));

	public enum Verdict {
		CORRETTA, PARZIALE, SBAGLIATA
	}

	public record NextQuestion(long id, String question) {
	}

	public record Evaluation(Verdict verdict, String comment, String expectedAnswer, UUID documentId, String filename,
			int page) {
	}

	record GeneratedQuestion(String domanda, String risposta) {
	}

	record GeneratedEvaluation(String commento, Verdict verdetto) {
	}

	private record Passage(long chunkId, String content) {
	}

	private record StoredQuestion(String question, String expectedAnswer, UUID documentId, String filename, int page,
			String content) {
	}

	private final JdbcTemplate jdbc;
	private final StructuredModel model;

	public QuizService(JdbcTemplate jdbc, StructuredModel model) {
		this.jdbc = jdbc;
		this.model = model;
	}

	/** @param documentId null per pescare da tutti i documenti dell'utente */
	public NextQuestion next(long ownerId, UUID documentId) {
		Passage passage = pickPassage(ownerId, documentId);
		List<String> alreadyAsked = jdbc.queryForList(
				"SELECT question FROM quiz_question WHERE chunk_id = ? ORDER BY id DESC LIMIT 5",
				String.class, passage.chunkId());

		String prompt = "Passaggio:\n" + passage.content();
		if (!alreadyAsked.isEmpty()) {
			prompt += "\n\nDomande già fatte, da non ripetere:\n- " + String.join("\n- ", alreadyAsked);
		}

		GeneratedQuestion generated = model.generate(QUESTION_PROMPT, prompt, QUESTION_SCHEMA, 0.7, GeneratedQuestion.class);
		if (isBlank(generated.domanda()) || isBlank(generated.risposta())) {
			throw StructuredModel.invalidOutput();
		}

		String question = withoutReferences(generated.domanda());
		Long id = jdbc.queryForObject(
				"INSERT INTO quiz_question (chunk_id, question, expected_answer) VALUES (?, ?, ?) RETURNING id",
				Long.class, passage.chunkId(), question, generated.risposta().trim());
		return new NextQuestion(id, question);
	}

	/** Una risposta vuota vale come "non lo so": mostra la soluzione senza chiamare il modello. */
	public Evaluation evaluate(long ownerId, long questionId, String answer) {
		StoredQuestion stored = jdbc.query("""
				SELECT q.question, q.expected_answer, d.id AS document_id, d.filename, c.page, c.content
				FROM quiz_question q JOIN chunk c ON c.id = q.chunk_id
				    JOIN document d ON d.id = c.document_id
				WHERE q.id = ? AND d.owner_id = ?
				""",
				(rs, rowNum) -> new StoredQuestion(rs.getString("question"), rs.getString("expected_answer"),
						rs.getObject("document_id", UUID.class), rs.getString("filename"), rs.getInt("page"),
						rs.getString("content")),
				questionId, ownerId).stream().findFirst()
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Domanda non trovata"));

		if (isBlank(answer)) {
			return new Evaluation(Verdict.SBAGLIATA, "Nessun problema: leggi la risposta e riprova più tardi.",
					stored.expectedAnswer(), stored.documentId(), stored.filename(), stored.page());
		}

		if (containsSolution(answer, stored.expectedAnswer())) {
			return new Evaluation(Verdict.CORRETTA, "Esatto, c'è tutto.", stored.expectedAnswer(), stored.documentId(),
					stored.filename(), stored.page());
		}

		String prompt = "Passaggio:\n" + stored.content()
				+ "\n\nDomanda: " + stored.question()
				+ "\n\nRisposta attesa: " + stored.expectedAnswer()
				+ "\n\nRisposta dello studente: " + answer.trim();
		GeneratedEvaluation result = model.generate(EVALUATION_PROMPT, prompt, EVALUATION_SCHEMA, 0,
				GeneratedEvaluation.class);
		if (result.verdetto() == null) {
			throw StructuredModel.invalidOutput();
		}
		return new Evaluation(result.verdetto(), result.commento(), stored.expectedAnswer(), stored.documentId(), stored.filename(), stored.page());
	}

	/** Prima i passaggi interrogati meno volte, in ordine casuale, così le domande coprono tutto il documento. */
	private Passage pickPassage(long ownerId, UUID documentId) {
		return jdbc.query("""
				SELECT c.id, c.content
				FROM chunk c JOIN document d ON d.id = c.document_id LEFT JOIN quiz_question q ON q.chunk_id = c.id
				WHERE d.owner_id = ? AND (?::uuid IS NULL OR d.id = ?::uuid)
				GROUP BY c.id
				ORDER BY (length(c.content) >= ?) DESC, count(q.id), random()
				LIMIT 1
				""",
				(rs, rowNum) -> new Passage(rs.getLong("id"), rs.getString("content")),
				ownerId, documentId, documentId, MIN_USEFUL_LENGTH).stream().findFirst()
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
						"Documento non trovato o senza testo"));
	}

	/** Toglie "secondo il testo" e simili: chi risponde non ha il passaggio davanti. */
	static String withoutReferences(String question) {
		String clean = question
				.replaceAll("(?iU),?\\s*\\b(secondo|in base a|nel|dal)l?\\s*(il|al)?\\s*(testo|passaggio)(\\s+(fornito|dato))?\\b,?", "")
				.replaceAll("\\s+", " ").replace(" ?", "?").trim();
		return clean.isEmpty() ? question.trim() : clean.substring(0, 1).toUpperCase(Locale.ITALIAN) + clean.substring(1);
	}

	/** Se nella risposta ci sono tutte le parole della soluzione non serve il giudizio del modello. */
	static boolean containsSolution(String answer, String solution) {
		List<String> given = List.of(ConceptKey.of(answer).split(" "));
		List<String> wanted = List.of(ConceptKey.of(solution).split(" "));
		// Una negazione può rovesciare il senso: in quel caso decide il modello
		return given.containsAll(wanted) && given.contains("non") == wanted.contains("non");
	}

	private static boolean isBlank(String text) {
		return text == null || text.isBlank();
	}
}
