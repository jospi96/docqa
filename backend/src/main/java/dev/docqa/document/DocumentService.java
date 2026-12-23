package dev.docqa.document;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import dev.docqa.document.TextChunker.Chunk;

@Service
public class DocumentService {

	/** indexed e learned contano i blocchi già cercabili e quelli da cui sono stati estratti i concetti. */
	public record DocumentSummary(UUID id, String filename, int pages, Instant createdAt, int chunks, int indexed,
			int learned) {
	}

	public record StoredFile(String filename, Path path) {
	}

	private record PageText(int page, String text) {
	}

	private final JdbcTemplate jdbc;
	private final Path storageDir;
	private final TextChunker chunker;

	public DocumentService(JdbcTemplate jdbc,
			@Value("${docqa.storage-dir}") String storageDir,
			@Value("${docqa.chunk-size}") int chunkSize,
			@Value("${docqa.chunk-overlap}") int chunkOverlap) {
		this.jdbc = jdbc;
		this.storageDir = Path.of(storageDir);
		this.chunker = new TextChunker(chunkSize, chunkOverlap);
	}

	public List<DocumentSummary> list(long ownerId) {
		return jdbc.query("""
				SELECT d.id, d.filename, d.pages, d.created_at,
				       count(c.id) AS chunks, count(c.embedding) AS indexed, count(c.learned_at) AS learned
				FROM document d LEFT JOIN chunk c ON c.document_id = d.id
				WHERE d.owner_id = ?
				GROUP BY d.id
				ORDER BY d.created_at DESC
				""",
				(rs, rowNum) -> new DocumentSummary(rs.getObject("id", UUID.class), rs.getString("filename"),
						rs.getInt("pages"), rs.getTimestamp("created_at").toInstant(), rs.getInt("chunks"),
						rs.getInt("indexed"), rs.getInt("learned")),
				ownerId);
	}

	/** Salva il testo; indicizzazione e concetti li calcola in background LearningWorker. */
	@Transactional
	public UUID upload(long ownerId, MultipartFile file) throws IOException {
		String filename = Objects.requireNonNullElse(file.getOriginalFilename(), "documento.pdf");
		if (!filename.toLowerCase().endsWith(".pdf") || file.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Carica un file PDF non vuoto");
		}

		byte[] bytes = file.getBytes();
		List<PageText> pages = extractPages(bytes);
		List<Chunk> chunks = new ArrayList<>();
		for (PageText page : pages) {
			chunks.addAll(chunker.split(page.page(), page.text()));
		}
		if (chunks.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"Il PDF non contiene testo: forse è una scansione, che per ora non so leggere");
		}

		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO document (id, owner_id, filename, pages) VALUES (?, ?, ?, ?)",
				id, ownerId, filename, pages.size());
		for (Chunk chunk : chunks) {
			jdbc.update("INSERT INTO chunk (document_id, page, position, content) VALUES (?, ?, ?, ?)",
					id, chunk.page(), chunk.position(), chunk.content());
		}

		Files.createDirectories(storageDir);
		Files.write(pathOf(id), bytes);
		return id;
	}

	public StoredFile file(long ownerId, UUID id) {
		String filename = jdbc.queryForList("SELECT filename FROM document WHERE id = ? AND owner_id = ?",
				String.class, id, ownerId).stream().findFirst().orElseThrow(DocumentService::notFound);
		if (!Files.exists(pathOf(id))) {
			throw notFound();
		}
		return new StoredFile(filename, pathOf(id));
	}

	/** Elimina il PDF con tutto ciò che ne deriva, compresi i concetti che non compaiono in altri documenti. */
	@Transactional
	public void delete(long ownerId, UUID id) throws IOException {
		if (jdbc.update("DELETE FROM document WHERE id = ? AND owner_id = ?", id, ownerId) == 0) {
			throw notFound();
		}
		jdbc.update("""
				DELETE FROM concept c
				WHERE c.owner_id = ? AND NOT EXISTS (SELECT 1 FROM concept_mention m WHERE m.concept_id = c.id)
				""", ownerId);
		Files.deleteIfExists(pathOf(id));
	}

	private Path pathOf(UUID id) {
		return storageDir.resolve(id + ".pdf");
	}

	private static ResponseStatusException notFound() {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, "Documento non trovato");
	}

	private static List<PageText> extractPages(byte[] bytes) {
		List<PageText> pages = new ArrayList<>();
		try (PDDocument pdf = Loader.loadPDF(bytes)) {
			PDFTextStripper stripper = new PDFTextStripper();
			for (int i = 1; i <= pdf.getNumberOfPages(); i++) {
				stripper.setStartPage(i);
				stripper.setEndPage(i);
				// PostgreSQL non accetta il carattere NUL, che alcuni PDF contengono
				pages.add(new PageText(i, stripper.getText(pdf).replace("\0", "")));
			}
		} catch (IOException e) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"Non riesco a leggere il PDF: è danneggiato o protetto da password");
		}
		return pages;
	}
}
