package dev.docqa.map;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import dev.docqa.learning.ConceptService.Edge;
import dev.docqa.map.ConceptMapService.MapContent;
import dev.docqa.map.ConceptMapService.MapEdge;
import dev.docqa.map.ConceptMapService.MapNode;

/** Sceglie dalla rete dei concetti quelli da mostrare in una mappa leggibile, partendo dal centro. */
final class MapPlanner {

	static final long DOCUMENT_ROOT = 0;

	private static final int MAX_NODES = 18;
	private static final int MAX_DEPTH = 2;
	private static final int MAX_ROOT_CHILDREN = 6;
	private static final int MAX_CHILDREN = 4;
	private static final int DOCUMENT_THEMES = 5;

	private MapPlanner() {
	}

	/** Mappa intorno a un concetto: prima ciò che gli è collegato, poi i soggetti trattati negli stessi passaggi. */
	static MapContent around(long root, Map<Long, String> names, List<Edge> edges, List<Long> relatedSubjects) {
		List<Edge> candidates = linksOf(root, edges);
		relatedSubjects.stream().filter(names::containsKey).forEach(id -> candidates.add(new Edge(root, id, "")));
		return expand(root, names, edges, candidates);
	}

	/** Mappa di un documento: al centro il titolo, da cui partono i concetti con più collegamenti. */
	static MapContent ofDocument(String title, Map<Long, String> names, List<Edge> edges) {
		Map<Long, Integer> links = new HashMap<>();
		for (Edge edge : edges) {
			links.merge(edge.source(), 1, Integer::sum);
			links.merge(edge.target(), 1, Integer::sum);
		}
		Map<Long, String> allNames = new HashMap<>(names);
		allNames.put(DOCUMENT_ROOT, title);
		List<Edge> themes = new ArrayList<>();
		links.entrySet().stream()
				.sorted(Map.Entry.<Long, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
				.limit(DOCUMENT_THEMES)
				.forEach(e -> themes.add(new Edge(DOCUMENT_ROOT, e.getKey(), "")));
		return expand(DOCUMENT_ROOT, allNames, edges, themes);
	}

	/** Prima ciò che il concetto fa, poi ciò che lo riguarda. */
	private static List<Edge> linksOf(long node, List<Edge> edges) {
		return edges.stream().filter(e -> e.source() == node || e.target() == node)
				.sorted(Comparator.comparing(e -> e.source() != node))
				.collect(Collectors.toCollection(ArrayList::new));
	}

	private static MapContent expand(long root, Map<Long, String> names, List<Edge> edges, List<Edge> fromRoot) {
		Map<Long, Integer> depths = new LinkedHashMap<>();
		depths.put(root, 0);
		List<Edge> chosen = new ArrayList<>();
		Deque<Long> queue = new ArrayDeque<>(List.of(root));
		while (!queue.isEmpty() && depths.size() < MAX_NODES) {
			long node = queue.remove();
			if (depths.get(node) == MAX_DEPTH) {
				continue;
			}
			int children = 0;
			for (Edge edge : node == root ? fromRoot : linksOf(node, edges)) {
				long other = edge.source() == node ? edge.target() : edge.source();
				if (children < (node == root ? MAX_ROOT_CHILDREN : MAX_CHILDREN) && depths.size() < MAX_NODES && !depths.containsKey(other)) {
					depths.put(other, depths.get(node) + 1);
					chosen.add(edge);
					queue.add(other);
					children++;
				}
			}
		}
		return new MapContent(
				depths.keySet().stream().map(id -> new MapNode(String.valueOf(id), names.get(id))).toList(),
				chosen.stream().map(e -> new MapEdge(String.valueOf(e.source()), String.valueOf(e.target()), e.label()))
						.toList());
	}
}
