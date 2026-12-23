package dev.docqa.map;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.docqa.map.ConceptMapService.Branch;
import dev.docqa.map.ConceptMapService.Detail;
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

	@Test
	void leFrasiInteriNonDiventanoRiquadri() {
		List<Link> links = ConceptMapService.links("Fotosintesi", List.of(
				new Branch("avviene nei", "Cloroplasti", List.of(
						new Detail("contengono la", "Clorofilla"),
						new Detail("", "presenti nelle cellule delle piante e delle alghe"))),
				new Branch("", "trasforma l'energia luminosa in energia chimica", List.of())));
		assertThat(links).containsExactly(
				new Link("Fotosintesi", "avviene nei", "Cloroplasti"),
				new Link("Cloroplasti", "contengono la", "Clorofilla"));
	}
}
