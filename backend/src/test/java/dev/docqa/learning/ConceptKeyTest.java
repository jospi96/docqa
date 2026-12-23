package dev.docqa.learning;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ConceptKeyTest {

	@Test
	void maiuscoleAccentiEArticoliNonContano() {
		assertThat(ConceptKey.of("  L'Autorità competente ")).isEqualTo(ConceptKey.of("autorita competente"));
	}

	@Test
	void singolareEPluraleCoincidono() {
		assertThat(ConceptKey.of("I cloroplasti")).isEqualTo(ConceptKey.of("cloroplasto"));
		assertThat(ConceptKey.of("cellule vegetali")).isEqualTo(ConceptKey.of("cellula vegetale"));
	}

	@Test
	void leParoleCorteRestanoDistinte() {
		assertThat(ConceptKey.of("porto")).isNotEqualTo(ConceptKey.of("porta"));
		assertThat(ConceptKey.of("La")).isEqualTo("la");
	}
}
