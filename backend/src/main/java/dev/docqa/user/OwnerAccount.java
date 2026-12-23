package dev.docqa.user;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Quando il server è raggiungibile da internet esiste un solo account. Le credenziali arrivano dalle variabili
 * d'ambiente DOCQA_OWNER_USERNAME e DOCQA_OWNER_PASSWORD, solo quando vanno create o cambiate.
 */
@Component
@Profile("online")
public class OwnerAccount implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(OwnerAccount.class);

	private final UserService users;
	private final String username;
	private final String password;

	public OwnerAccount(UserService users, @Value("${docqa.owner.username:}") String username,
			@Value("${docqa.owner.password:}") String password) {
		this.users = users;
		this.username = username;
		this.password = password;
	}

	@Override
	public void run(ApplicationArguments args) {
		if (!username.isBlank() && !password.isBlank()) {
			users.setOwner(username, password);
			log.info("Credenziali del proprietario aggiornate");
		} else if (!users.hasUsers()) {
			throw new IllegalStateException("Nessun account: avvia docqa dal pannello, che crea le credenziali");
		}
	}
}
