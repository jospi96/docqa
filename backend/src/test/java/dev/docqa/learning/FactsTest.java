package dev.docqa.learning;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.docqa.learning.Facts.Extraction;
import dev.docqa.learning.Facts.Fact;

class FactsTest {

	private static final String PASSAGE = "Nelle piante avviene la fotosintesi. La fotosintesi avviene nei cloroplasti. "
			+ "Una parte dell'energia si disperde. Il ciclo di Calvin fissa l'anidride";

	@Test
	void accettaSoloFattiConConcettiPresentiNelPassaggio() {
		List<Fact> facts = Facts.supported(new Extraction(List.of(
				new Fact("La fotosintesi", "avviene nel", "cloroplasto"),
				new Fact("lava", "forma", "basalto"),
				new Fact("fotosintesi", "è", "la fotosintesi"),
				new Fact("fotosintesi", "avviene", "nelle piante avviene la fotosintesi"),
				new Fact("una parte", "è", "energia"))), PASSAGE);
		assertThat(facts).containsExactly(new Fact("fotosintesi", "avviene nel", "cloroplasto"));
	}

	@Test
	void spiegaConLaFraseCheIniziaConIlConcetto() {
		assertThat(Facts.explain("fotosintesi", PASSAGE)).isEqualTo("La fotosintesi avviene nei cloroplasti.");
		assertThat(Facts.explain("energia", PASSAGE)).isEqualTo("Una parte dell'energia si disperde.");
	}

	@Test
	void nonSpiegaConFrasiTroncate() {
		assertThat(Facts.explain("ciclo di Calvin", PASSAGE)).isEmpty();
	}
}
