package dev.docqa.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.RestClientException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;

/** Traduce gli errori previsti in un messaggio leggibile, che la pagina mostra così com'è. */
@RestControllerAdvice
public class ApiExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

	public record ErrorMessage(String message) {
	}

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<ErrorMessage> status(ResponseStatusException e) {
		return ResponseEntity.status(e.getStatusCode()).body(new ErrorMessage(e.getReason()));
	}

	@ExceptionHandler(MaxUploadSizeExceededException.class)
	public ResponseEntity<ErrorMessage> tooLarge(MaxUploadSizeExceededException e) {
		return ResponseEntity.status(HttpStatus.BAD_REQUEST)
				.body(new ErrorMessage("Il file è troppo grande: il massimo è 50 MB"));
	}

	@ExceptionHandler(RestClientException.class)
	public ResponseEntity<ErrorMessage> modelUnavailable(RestClientException e) {
		log.warn("Chiamata a Ollama non riuscita", e);
		return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
				.body(new ErrorMessage("Ollama non risponde: controlla che sia avviato e che i modelli siano installati"));
	}
}
