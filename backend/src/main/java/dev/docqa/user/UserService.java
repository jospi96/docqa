package dev.docqa.user;

import java.nio.charset.StandardCharsets;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class UserService implements UserDetailsService {

	private static final int MIN_PASSWORD_LENGTH = 8;

	/** bcrypt non accetta password più lunghe. */
	private static final int MAX_PASSWORD_BYTES = 72;

	private final JdbcTemplate jdbc;
	private final PasswordEncoder passwordEncoder;
	private final boolean registrationOpen;
	private final boolean singleUser;

	public UserService(JdbcTemplate jdbc, PasswordEncoder passwordEncoder,
			@Value("${docqa.registration-open}") boolean registrationOpen,
			@Value("${docqa.single-user}") boolean singleUser) {
		this.jdbc = jdbc;
		this.passwordEncoder = passwordEncoder;
		this.registrationOpen = registrationOpen;
		this.singleUser = singleUser;
	}

	@Override
	public AppUser loadUserByUsername(String username) {
		// Con un solo utente ammesso può entrare il primo registrato, il proprietario: gli altri restano sospesi
		return jdbc.query("""
				SELECT id, username, password_hash FROM app_user
				WHERE lower(username) = lower(?) AND (NOT ? OR id = (SELECT min(id) FROM app_user))
				""",
				(rs, rowNum) -> new AppUser(rs.getLong("id"), rs.getString("username"), rs.getString("password_hash")),
				username.trim(), singleUser).stream().findFirst()
				.orElseThrow(() -> new UsernameNotFoundException("Utente non trovato"));
	}

	public boolean isRegistrationOpen() {
		return registrationOpen;
	}

	public boolean hasUsers() {
		return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM app_user)", Boolean.class));
	}

	@Transactional
	public void register(String username, String password) {
		if (!registrationOpen) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Le registrazioni sono chiuse");
		}
		Long id = insert(username, password);
		claimDocuments(id);
	}

	/** Cambia nome e password del primo account, che conserva i suoi documenti, oppure lo crea se non c'è. */
	@Transactional
	public void setOwner(String username, String password) {
		validate(username, password);
		int updated = jdbc.update("""
				UPDATE app_user SET username = ?, password_hash = ? WHERE id = (SELECT min(id) FROM app_user)
				""", username.trim(), passwordEncoder.encode(password));
		if (updated == 0) {
			claimDocuments(insert(username, password));
		}
	}

	private static void validate(String username, String password) {
		if (username == null || !username.trim().matches("[\\p{L}\\p{N}._@-]{3,60}")) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"Il nome utente deve avere da 3 a 60 caratteri, senza spazi");
		}
		if (password == null || password.length() < MIN_PASSWORD_LENGTH
				|| password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La password deve avere da 8 a 72 caratteri");
		}
	}

	private Long insert(String username, String password) {
		validate(username, password);
		try {
			return jdbc.queryForObject("INSERT INTO app_user (username, password_hash) VALUES (?, ?) RETURNING id",
					Long.class, username.trim(), passwordEncoder.encode(password));
		} catch (DuplicateKeyException e) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Questo nome utente esiste già");
		}
	}

	private void claimDocuments(long id) {
		jdbc.update("UPDATE document SET owner_id = ? WHERE owner_id IS NULL", id);
	}
}
