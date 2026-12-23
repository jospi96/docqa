package dev.docqa.learning;

import java.text.Normalizer;
import java.util.Locale;

/** Chiave che fa coincidere scritture diverse dello stesso concetto: "Il Ricorso" e "ricorso". */
public final class ConceptKey {

	private ConceptKey() {
	}

	public static String of(String name) {
		if (name == null) {
			return "";
		}
		String plain = Normalizer.normalize(name, Normalizer.Form.NFD)
				.replaceAll("\\p{M}", "")
				.toLowerCase(Locale.ITALIAN)
				.replaceAll("[^\\p{L}\\p{N}]+", " ")
				.trim();
		return plain.replaceFirst("^(il|lo|la|i|gli|le|l|un|uno|una) (?=.)", "");
	}
}
