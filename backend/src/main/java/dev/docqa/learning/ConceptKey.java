package dev.docqa.learning;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/** Chiave che fa coincidere scritture diverse dello stesso concetto: "Il cloroplasto" e "cloroplasti". */
public final class ConceptKey {

	/** Le parole più corte cambiano spesso significato con la vocale finale: "porto" e "porta". */
	private static final int MIN_LENGTH_TO_TRIM = 6;

	private ConceptKey() {
	}

	public static String of(String name) {
		return normalize(words(name).replaceFirst("^(il|lo|la|i|gli|le|l|un|uno|una) (?=.)", ""));
	}

	/** Un intero testo nella stessa forma delle chiavi, per cercarle al suo interno. */
	static String ofText(String text) {
		return normalize(words(text));
	}

	/** Solo parole minuscole senza accenti, separate da uno spazio. */
	static String words(String text) {
		if (text == null) {
			return "";
		}
		return Normalizer.normalize(text, Normalizer.Form.NFD)
				.replaceAll("\\p{M}", "")
				.toLowerCase(Locale.ITALIAN)
				.replaceAll("[^\\p{L}\\p{N}]+", " ")
				.trim();
	}

	/** Toglie la vocale finale, che di solito distingue solo singolare e plurale. */
	private static String normalize(String words) {
		return Arrays.stream(words.split(" "))
				.map(w -> w.length() >= MIN_LENGTH_TO_TRIM ? w.replaceFirst("[aeiou]$", "") : w)
				.collect(Collectors.joining(" "));
	}
}
