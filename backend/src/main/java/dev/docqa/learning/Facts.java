package dev.docqa.learning;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.docqa.ai.StructuredModel;
import dev.docqa.ai.StructuredModel.Example;

/**
 * Fatti elementari estratti da un passaggio: "la fase luminosa — libera — ossigeno". È un compito alla portata di un
 * modello piccolo, e ogni fatto si può controllare sul testo prima di accettarlo.
 */
final class Facts {

	private static final int MAX_NAME_LENGTH = 45;
	private static final int MAX_NAME_WORDS = 4;
	private static final int MAX_VERB_LENGTH = 35;

	/** Parole che da sole non sono un concetto. */
	private static final Set<String> NOT_CONCEPTS = Set.of("esso", "essa", "essi", "questo", "questa", "quello",
			"quella", "ciò", "cio", "parte", "una parte", "resto", "il resto", "modo", "modi", "tre modi", "due fasi",
			"esempio", "cosa", "testo", "passaggio");

	static final String PROMPT = """
			Estrai da un passaggio di studio i fatti più importanti, in italiano, ognuno come soggetto, verbo e oggetto.
			- soggetto e oggetto: un termine di studio, da 1 a 3 parole, scritto come nel passaggio e senza articolo.
			  Mai una frase, mai un verbo, mai un pronome.
			- verbo: da 1 a 4 parole, con la preposizione se serve: "avviene in", "è un tipo di", "produce".
			- un solo oggetto per fatto: se sono due, scrivi due fatti.
			Letti di seguito devono formare una frase vera secondo il passaggio. Non aggiungere nulla che non ci sia.
			""";

	static final Example EXAMPLE = new Example("""
			Passaggio:
			I vulcani eruttano lava, cioè magma arrivato in superficie. Raffreddandosi la lava forma rocce come il \
			basalto e l'ossidiana. I vulcani a scudo hanno pendii dolci.""", """
			{"fatti":[{"soggetto":"vulcani","verbo":"eruttano","oggetto":"lava"},\
			{"soggetto":"lava","verbo":"deriva dal","oggetto":"magma"},\
			{"soggetto":"lava","verbo":"raffreddandosi forma","oggetto":"basalto"},\
			{"soggetto":"lava","verbo":"raffreddandosi forma","oggetto":"ossidiana"},\
			{"soggetto":"vulcani a scudo","verbo":"hanno","oggetto":"pendii dolci"}]}""");

	static final Map<String, Object> SCHEMA = StructuredModel.object(
			StructuredModel.field("fatti", StructuredModel.array(StructuredModel.object(
					StructuredModel.field("soggetto", StructuredModel.text()),
					StructuredModel.field("verbo", StructuredModel.text()),
					StructuredModel.field("oggetto", StructuredModel.text())), 10)));

	record Fact(String soggetto, String verbo, String oggetto) {
	}

	record Extraction(List<Fact> fatti) {
	}

	private Facts() {
	}

	/** Tiene solo i fatti tra due concetti diversi che compaiono davvero nel passaggio. */
	static List<Fact> supported(Extraction extraction, String passage) {
		List<Fact> supported = new ArrayList<>();
		if (extraction.fatti() == null) {
			return supported;
		}
		String text = " " + ConceptKey.ofText(passage) + " ";
		for (Fact fact : extraction.fatti()) {
			if (isConcept(fact.soggetto(), text) && isConcept(fact.oggetto(), text)
					&& fact.verbo() != null && !fact.verbo().isBlank() && fact.verbo().length() <= MAX_VERB_LENGTH
					&& !ConceptKey.of(fact.soggetto()).equals(ConceptKey.of(fact.oggetto()))) {
				supported.add(new Fact(clean(fact.soggetto()), fact.verbo().trim(), clean(fact.oggetto())));
			}
		}
		return supported;
	}

	private static boolean isConcept(String name, String text) {
		String key = ConceptKey.of(name);
		return key.length() >= 2 && name.length() <= MAX_NAME_LENGTH && key.split(" ").length <= MAX_NAME_WORDS
				&& !NOT_CONCEPTS.contains(ConceptKey.words(name)) && text.contains(" " + key + " ");
	}

	private static String clean(String name) {
		return name.trim().replaceFirst("(?iU)^(il|lo|la|i|gli|le|un|uno|una)\\s+|^(l|un)['’]\\s*", "");
	}

	/** La frase che spiega meglio il concetto: quella che inizia con il suo nome, altrimenti la prima che lo cita. */
	static String explain(String name, String passage) {
		String key = ConceptKey.of(name);
		String first = "";
		for (String sentence : passage.split("(?<=[.!?])\\s+")) {
			if (!sentence.matches("(?s).*[.!?]$") || !(" " + ConceptKey.ofText(sentence) + " ").contains(" " + key + " ")) {
				continue;
			}
			if ((ConceptKey.of(sentence) + " ").startsWith(key + " ")) {
				return sentence.trim();
			}
			if (first.isEmpty()) {
				first = sentence.trim();
			}
		}
		return first;
	}
}
