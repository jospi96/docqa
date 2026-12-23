package dev.docqa.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class EmbeddingServiceTest {

	@Test
	void vettoreConvertitoNelFormatoPgvector() {
		assertThat(EmbeddingService.toPgVector(List.of(0.5, -1.0, 0.25)))
				.isEqualTo("[0.5,-1.0,0.25]");
	}
}
