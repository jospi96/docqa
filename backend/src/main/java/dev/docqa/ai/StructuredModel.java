package dev.docqa.ai;

import java.util.LinkedHashMap;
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
		return generate(system, null, prompt, schema, temperature, type);
	}

	/** Con un esempio già svolto il modello capisce meglio la forma richiesta. */
	public <T> T generate(String system, Example example, String prompt, Map<String, Object> schema,
			double temperature, Class<T> type) {
		for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
			try {
				T value = json.readValue(ollama.chatJson(system, example, prompt, schema, temperature), type);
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

	public record Example(String input, String output) {
	}

	public record Field(String name, Map<String, Object> schema) {
	}

	public static Field field(String name, Map<String, Object> schema) {
		return new Field(name, schema);
	}

	/**
	 * Schema di un oggetto con tutti i campi obbligatori. L'ordine conta: il modello scrive i campi in questa
	 * sequenza, quindi ognuno può basarsi solo su quelli che lo precedono.
	 */
	public static Map<String, Object> object(Field... fields) {
		Map<String, Object> properties = new LinkedHashMap<>();
		for (Field field : fields) {
			properties.put(field.name(), field.schema());
		}
		return Map.of("type", "object", "properties", properties, "required", List.copyOf(properties.keySet()));
	}

	public static Map<String, Object> text() {
		return Map.of("type", "string");
	}

	public static Map<String, Object> array(Map<String, Object> items, int maxItems) {
		return Map.of("type", "array", "items", items, "maxItems", maxItems);
	}
}
