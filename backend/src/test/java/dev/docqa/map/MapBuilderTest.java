package dev.docqa.map;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.docqa.map.ConceptMapService.MapContent;
import dev.docqa.map.ConceptMapService.MapEdge;
import dev.docqa.map.MapBuilder.Link;

class MapBuilderTest {

	@Test
	void unisceIDoppioniEIgnoraICollegamentiAStesso() {
		MapContent map = MapBuilder.build("Ricorso", List.of(
				new Link("Il ricorso", "ha", "Termine"),
				new Link("ricorso", "prevede", "termine"),
				new Link("Termine", "è", "termine")));
		assertThat(map.nodes()).hasSize(2);
		assertThat(map.edges()).containsExactly(new MapEdge("ricorso", "termine", "ha"));
	}

	@Test
	void collegaAlTitoloIGruppiIsolati() {
		MapContent map = MapBuilder.build("Ricorso", List.of(
				new Link("Ente", "invia", "Notifica"),
				new Link("Notifica", "avvia", "Termine")));
		assertThat(map.edges()).hasSize(3).contains(new MapEdge("ricorso", "ente", ""));
	}
}
