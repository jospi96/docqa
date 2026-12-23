package dev.docqa.learning;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ConceptKeyTest {

	@Test
	void maiuscoleAccentiEArticoliNonContano() {
		assertThat(ConceptKey.of("  L'Autorità competente ")).isEqualTo("autorita competente");
		assertThat(ConceptKey.of("Il ricorso")).isEqualTo(ConceptKey.of("ricorso"));
	}

	@Test
	void unArticoloDaSoloOUnaParolaCheIniziaUgualeRestanoIntatti() {
		assertThat(ConceptKey.of("La")).isEqualTo("la");
		assertThat(ConceptKey.of("Lavoro")).isEqualTo("lavoro");
	}
}
