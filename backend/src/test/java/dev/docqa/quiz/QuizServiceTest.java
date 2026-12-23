package dev.docqa.quiz;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class QuizServiceTest {

	@Test
	void riconosceLaSoluzioneScrittaConAltreParoleIntorno() {
		assertThat(QuizService.containsSolution("Secondo me è l'ATP", "ATP")).isTrue();
		assertThat(QuizService.containsSolution("nei cloroplasti", "Nel cloroplasto")).isFalse();
		assertThat(QuizService.containsSolution("non è l'ATP", "ATP")).isFalse();
		assertThat(QuizService.containsSolution("glicolisi", "glicolisi e ciclo di Krebs")).isFalse();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			Quali sono i modi di trasmissione del calore secondo il testo?|Quali sono i modi di trasmissione del calore?
			Secondo il testo, quali sono le tre tappe?|Quali sono le tre tappe?
			Qual è, secondo il passaggio, la definizione di energia?|Qual è la definizione di energia?
			Come si riconosce l'ATP nel testo?|Come si riconosce l'ATP?
			In base al testo fornito, che cos'è l'ATP?|Che cos'è l'ATP?
			Che cosa afferma il secondo principio?|Che cosa afferma il secondo principio?
			Quale contesto favorisce la glicolisi?|Quale contesto favorisce la glicolisi?
			""")
	void toglieIRiferimentiAlTesto(String question, String expected) {
		assertThat(QuizService.withoutReferences(question)).isEqualTo(expected);
	}
}
