package dev.docqa.document;

import java.util.ArrayList;
import java.util.List;

/**
 * Divide il testo di una pagina in blocchi di lunghezza fissa con sovrapposizione.
 * Gli spazi vengono normalizzati, così i blocchi non contengono ripetizioni di a capo.
 */
public final class TextChunker {

	public record Chunk(int page, int position, String content) {
	}

	private final int size;
	private final int overlap;

	public TextChunker(int size, int overlap) {
		if (size <= 0) {
			throw new IllegalArgumentException("size deve essere positivo");
		}
		if (overlap < 0 || overlap >= size) {
			throw new IllegalArgumentException("overlap deve essere compreso tra 0 e size - 1");
		}
		this.size = size;
		this.overlap = overlap;
	}

	public List<Chunk> split(int page, String text) {
		List<Chunk> chunks = new ArrayList<>();
		String normalized = text.replaceAll("\\s+", " ").trim();
		if (normalized.isEmpty()) {
			return chunks;
		}
		int start = 0;
		int position = 0;
		while (start < normalized.length()) {
			int end = Math.min(start + size, normalized.length());
			chunks.add(new Chunk(page, position++, normalized.substring(start, end)));
			if (end == normalized.length()) {
				break;
			}
			start = end - overlap;
		}
		return chunks;
	}
}
