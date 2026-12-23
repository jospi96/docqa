package dev.docqa.map;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.docqa.learning.ConceptService.Edge;
import dev.docqa.map.ConceptMapService.MapContent;
import dev.docqa.map.ConceptMapService.MapEdge;
import dev.docqa.map.ConceptMapService.MapNode;

class MapPlannerTest {

	private static final Map<Long, String> NAMES = Map.of(1L, "fotosintesi", 2L, "cloroplasto", 3L, "clorofilla",
			4L, "calore", 5L, "conduzione");
	private static final List<Edge> EDGES = List.of(new Edge(1, 2, "avviene nel"), new Edge(2, 3, "contiene"),
			new Edge(3, 1, "serve alla"), new Edge(4, 5, "si trasmette per"));

	@Test
	void intornoAUnConcettoCiSonoICollegamentiEISoggettiVicini() {
		MapContent map = MapPlanner.around(1, NAMES, EDGES, List.of(2L, 4L));
		assertThat(map.nodes()).extracting(MapNode::name).containsExactly("fotosintesi", "cloroplasto", "clorofilla", "calore",
				"conduzione");
		assertThat(map.edges()).contains(new MapEdge("1", "2", "avviene nel"), new MapEdge("1", "4", ""));
	}

	@Test
	void laMappaDelDocumentoParteDalTitoloEToccaTuttiITemi() {
		MapContent map = MapPlanner.ofDocument("Dispensa", NAMES, EDGES);
		assertThat(map.nodes().get(0).name()).isEqualTo("Dispensa");
		assertThat(map.nodes()).hasSize(6);
		assertThat(map.edges()).hasSize(5);
	}
}
