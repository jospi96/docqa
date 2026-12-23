package dev.docqa.learning;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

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

	/** Evita di spezzare "luce rossa e blu", dove la seconda parola è solo un aggettivo. */
	private static final int MIN_SPLIT_LENGTH = 4;

	/** Un concetto non inizia così: sono pronomi, quantità o parole generiche. */
	private static final Set<String> NOT_FIRST_WORDS = Set.of("esso", "essa", "essi", "esse", "questo", "questa",
			"quello", "quella", "cio", "che", "parte", "resto", "modo", "modi", "forma", "forme", "esempio", "cosa",
			"testo", "passaggio", "secondo", "piu", "meno", "molto", "molta", "molti", "molte", "alcuni", "alcune",
			"ogni", "tutto", "tutti", "tutte", "solo", "non", "due", "tre", "quattro", "cinque", "altro", "altri");

	/** Preposizioni con cui il modello a volte inizia l'oggetto: il loro posto è alla fine del verbo. */
	private static final Pattern LEADING_PREPOSITION = Pattern.compile("(?iU)^(in|nel|nello|nella|nei|negli|nelle|nell['’]"
			+ "|per|con|senza|come|attraverso|da|dal|dallo|dalla|dai|dagli|dalle|dall['’]|di|del|dello|della|dei|degli|delle"
			+ "|dell['’]|a|al|allo|alla|ai|agli|alle|all['’]|su|sul|sullo|sulla|sui|sugli|sulle|sull['’]|tra|fra)\\s*(?=\\S)"
			+ "(?<=\\s|['’])");

	static final String PROMPT = """
			Estrai da un passaggio di studio i fatti più importanti, in italiano, ognuno come soggetto, verbo e oggetto.
			- soggetto e oggetto: un termine di studio, da 1 a 3 parole, scritto come nel passaggio e senza articolo.
			  Mai una frase, mai un verbo, mai un pronome.
			- verbo: da 1 a 4 parole, al presente, con la preposizione se serve: "avviene in", "è un tipo di", "produce".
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
		for (Fact fact : extraction.fatti().stream().flatMap(Facts::tidy).toList()) {
			if (isConcept(fact.soggetto(), text) && isConcept(fact.oggetto(), text)
					&& !fact.verbo().isBlank() && fact.verbo().length() <= MAX_VERB_LENGTH
					&& !ConceptKey.of(fact.soggetto()).equals(ConceptKey.of(fact.oggetto()))) {
				supported.add(new Fact(clean(fact.soggetto()), fact.verbo().trim(), clean(fact.oggetto())));
			}
		}
		return supported;
	}

	/** Sposta la preposizione sul verbo e divide "glucosio e ossigeno" in due fatti. */
	private static Stream<Fact> tidy(Fact fact) {
		if (fact.soggetto() == null || fact.verbo() == null || fact.oggetto() == null
				|| fact.oggetto().trim().split("\\s+").length > MAX_NAME_WORDS) {
			return Stream.empty();
		}
		String verb = fact.verbo().trim();
		String object = fact.oggetto().trim();
		Matcher preposition = LEADING_PREPOSITION.matcher(object);
		if (preposition.find()) {
			verb = verb + " " + preposition.group(1);
			object = object.substring(preposition.end());
		}
		String finalVerb = verb;
		String[] parts = object.split("\\s+e\\s+");
		boolean separable = parts.length == 2 && parts[0].length() >= MIN_SPLIT_LENGTH && parts[1].length() >= MIN_SPLIT_LENGTH;
		return (separable ? Stream.of(parts) : Stream.of(object))
				.map(part -> new Fact(fact.soggetto(), finalVerb, part));
	}

	private static boolean isConcept(String name, String text) {
		String key = ConceptKey.of(name);
		return key.length() >= 2 && name.length() <= MAX_NAME_LENGTH && key.split(" ").length <= MAX_NAME_WORDS
				&& !NOT_FIRST_WORDS.contains(ConceptKey.words(clean(name)).split(" ")[0]) && text.contains(" " + key + " ");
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
