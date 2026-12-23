package dev.docqa.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.docqa.document.TextChunker.Chunk;

class TextChunkerTest {

	@Test
	void testoVuotoNonProduceBlocchi() {
		assertThat(new TextChunker(100, 10).split(1, "   \n  ")).isEmpty();
	}

	@Test
	void testoCortoProduceUnSoloBlocco() {
		List<Chunk> chunks = new TextChunker(100, 10).split(3, "Ciao  mondo");
		assertThat(chunks).containsExactly(new Chunk(3, 0, "Ciao mondo"));
	}

	@Test
	void blocchiSiSovrappongono() {
		List<Chunk> chunks = new TextChunker(10, 3).split(1, "abcdefghijklmnopqrstuvwxyz");
		assertThat(chunks.get(0).content()).isEqualTo("abcdefghij");
		assertThat(chunks.get(1).content()).isEqualTo("hijklmnopq");
		assertThat(chunks.get(chunks.size() - 1).content()).endsWith("xyz");
	}

	@Test
	void overlapNonValidoRifiutato() {
		assertThatThrownBy(() -> new TextChunker(10, 10)).isInstanceOf(IllegalArgumentException.class);
	}
}
