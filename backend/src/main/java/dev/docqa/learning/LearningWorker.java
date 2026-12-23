package dev.docqa.learning;

import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import dev.docqa.ai.EmbeddingService;

/**
 * Studia i documenti in background, un passo alla volta: prima li rende cercabili, poi ne estrae i concetti.
 * L'avanzamento è nel database, quindi dopo un riavvio riprende da dove era arrivato.
 */
@Component
public class LearningWorker {

	private static final Logger log = LoggerFactory.getLogger(LearningWorker.class);

	private static final Duration PAUSE_WHEN_UNAVAILABLE = Duration.ofSeconds(30);

	private final EmbeddingService embeddings;
	private final ConceptService concepts;

	private volatile boolean modelAvailable = true;
	private Instant pausedUntil = Instant.MIN;

	public LearningWorker(EmbeddingService embeddings, ConceptService concepts) {
		this.embeddings = embeddings;
		this.concepts = concepts;
	}

	public boolean isModelAvailable() {
		return modelAvailable;
	}

	@Scheduled(fixedDelay = 2000)
	public void step() {
		if (Instant.now().isBefore(pausedUntil)) {
			return;
		}
		try {
			if (embeddings.embedNextBatch() || concepts.learnNextPassage()) {
				modelAvailable = true;
			}
		} catch (RestClientException e) {
			if (modelAvailable) {
				log.warn("Ollama non risponde, lo studio dei documenti riprende appena torna disponibile: {}",
						e.getMessage());
			}
			modelAvailable = false;
			pausedUntil = Instant.now().plus(PAUSE_WHEN_UNAVAILABLE);
		}
	}
}
