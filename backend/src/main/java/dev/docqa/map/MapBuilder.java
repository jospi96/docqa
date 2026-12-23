package dev.docqa.map;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.docqa.learning.ConceptKey;

/** Trasforma i collegamenti proposti dal modello in una mappa senza doppioni e tutta collegata al titolo. */
final class MapBuilder {

	record Link(String da, String relazione, String a) {
	}

	private MapBuilder() {
	}

	/** Il primo nodo è sempre il titolo. */
	static ConceptMapService.MapContent build(String title, List<Link> links) {
		Map<String, String> names = new LinkedHashMap<>();
		names.put(ConceptKey.of(title), title.trim());
		List<ConceptMapService.MapEdge> edges = new ArrayList<>();
		Set<String> pairs = new HashSet<>();
		for (Link link : links) {
			String from = ConceptKey.of(link.da());
			String to = ConceptKey.of(link.a());
			if (from.isEmpty() || to.isEmpty() || from.equals(to) || !pairs.add(from + "|" + to)) {
				continue;
			}
			names.putIfAbsent(from, link.da().trim());
			names.putIfAbsent(to, link.a().trim());
			edges.add(new ConceptMapService.MapEdge(from, to, link.relazione() == null ? "" : link.relazione().trim()));
		}

		String root = ConceptKey.of(title);
		Set<String> reached = new HashSet<>();
		visit(root, edges, reached);
		for (String node : names.keySet()) {
			if (!reached.contains(node)) {
				edges.add(new ConceptMapService.MapEdge(root, node, ""));
				visit(node, edges, reached);
			}
		}
		List<ConceptMapService.MapNode> nodes = names.entrySet().stream()
				.map(e -> new ConceptMapService.MapNode(e.getKey(), e.getValue())).toList();
		return new ConceptMapService.MapContent(nodes, List.copyOf(edges));
	}

	private static void visit(String start, List<ConceptMapService.MapEdge> edges, Set<String> reached) {
		Deque<String> queue = new ArrayDeque<>(List.of(start));
		reached.add(start);
		while (!queue.isEmpty()) {
			String node = queue.remove();
			for (ConceptMapService.MapEdge edge : edges) {
				String other = edge.source().equals(node) ? edge.target() : edge.target().equals(node) ? edge.source() : null;
				if (other != null && reached.add(other)) {
					queue.add(other);
				}
			}
		}
	}
}
