package dev.docqa.ai;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** Chiede al modello una risposta in JSON con una forma precisa e la converte in un oggetto. */
@Component
public class StructuredModel {

	private static final int MAX_ATTEMPTS = 2;

	private final OllamaClient ollama;
	private final JsonMapper json;

	public StructuredModel(OllamaClient ollama, JsonMapper json) {
		this.ollama = ollama;
		this.json = json;
	}

	/** I modelli piccoli a volte producono un JSON troncato: in quel caso si riprova una volta. */
	public <T> T generate(String system, String prompt, Map<String, Object> schema, double temperature,
			Class<T> type) {
		for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
			try {
				T value = json.readValue(ollama.chatJson(system, prompt, schema, temperature), type);
				if (value != null) {
					return value;
				}
			} catch (JacksonException e) {
				// si passa al tentativo successivo
			}
		}
		throw invalidOutput();
	}

	public static ResponseStatusException invalidOutput() {
		return new ResponseStatusException(HttpStatus.BAD_GATEWAY,
				"Il modello ha dato una risposta non valida, riprova");
	}

	/** Schema di un oggetto con tutti i campi obbligatori. */
	public static Map<String, Object> object(Map<String, Object> properties) {
		return Map.of("type", "object", "properties", properties, "required", List.copyOf(properties.keySet()));
	}

	public static Map<String, Object> text() {
		return Map.of("type", "string");
	}

	public static Map<String, Object> array(Map<String, Object> items, int maxItems) {
		return Map.of("type", "array", "items", items, "maxItems", maxItems);
	}
}
