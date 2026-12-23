package dev.docqa.learning;

import java.text.Normalizer;
import java.util.Locale;

/** Chiave che fa coincidere scritture diverse dello stesso concetto: "Il Ricorso" e "ricorso". */
public final class ConceptKey {

	private ConceptKey() {
	}

	public static String of(String name) {
		return words(name).replaceFirst("^(il|lo|la|i|gli|le|l|un|uno|una) (?=.)", "");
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
}
