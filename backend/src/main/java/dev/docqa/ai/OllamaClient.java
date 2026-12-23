package dev.docqa.ai;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Client minimo per le API HTTP di Ollama: embedding per la ricerca e chat per le risposte.
 */
@Component
public class OllamaClient {

	private record EmbedRequest(String model, List<String> input) {
	}

	private record EmbedResponse(List<List<Double>> embeddings) {
	}

	private record ChatMessage(String role, String content) {
	}

	private record ChatResponse(ChatMessage message) {
	}

	/** Uguale per tutte le richieste: cambiarlo costringerebbe Ollama a ricaricare il modello. */
	private static final int CONTEXT_TOKENS = 4096;

	private static final int MAX_ANSWER_TOKENS = 1024;

	private final RestClient http;
	private final String embeddingModel;
	private final String chatModel;

	public OllamaClient(@Value("${docqa.ollama.base-url}") String baseUrl,
			@Value("${docqa.ollama.embedding-model}") String embeddingModel,
			@Value("${docqa.ollama.chat-model}") String chatModel) {
		this.http = RestClient.builder().baseUrl(baseUrl).build();
		this.embeddingModel = embeddingModel;
		this.chatModel = chatModel;
	}

	public List<List<Double>> embed(List<String> texts) {
		EmbedResponse response = http.post()
				.uri("/api/embed")
				.body(new EmbedRequest(embeddingModel, texts))
				.retrieve()
				.body(EmbedResponse.class);
		if (response == null || response.embeddings() == null || response.embeddings().size() != texts.size()) {
			throw new IllegalStateException("Risposta di embedding non valida da Ollama");
		}
		return response.embeddings();
	}

	public String chat(String system, String user) {
		return send(system, user, null, 0.2);
	}

	/**
	 * Come {@link #chat}, ma obbliga il modello a rispondere con un JSON conforme allo schema.
	 *
	 * @param temperature 0 per risposte stabili, valori più alti per risposte più varie
	 */
	public String chatJson(String system, String user, Map<String, Object> schema, double temperature) {
		return send(system, user, schema, temperature);
	}

	private String send(String system, String user, Map<String, Object> schema, double temperature) {
		Map<String, Object> request = new LinkedHashMap<>();
		request.put("model", chatModel);
		request.put("messages", List.of(new ChatMessage("system", system), new ChatMessage("user", user)));
		request.put("stream", false);
		if (schema != null) {
			request.put("format", schema);
		}
		request.put("options", Map.of(
				"temperature", temperature,
				"num_ctx", CONTEXT_TOKENS,
				"num_predict", MAX_ANSWER_TOKENS));
		ChatResponse response = http.post()
				.uri("/api/chat")
				.body(request)
				.retrieve()
				.body(ChatResponse.class);
		if (response == null || response.message() == null) {
			throw new IllegalStateException("Risposta vuota da Ollama");
		}
		return response.message().content();
	}
}
