package dev.docqa.user;

import java.util.Collection;
import java.util.List;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/** Utente autenticato: l'id serve a limitare ogni query ai suoi dati. */
public class AppUser implements UserDetails {

	private static final long serialVersionUID = 1L;

	private final long id;
	private final String username;
	private final String passwordHash;

	public AppUser(long id, String username, String passwordHash) {
		this.id = id;
		this.username = username;
		this.passwordHash = passwordHash;
	}

	public long getId() {
		return id;
	}

	@Override
	public String getUsername() {
		return username;
	}

	@Override
	public String getPassword() {
		return passwordHash;
	}

	@Override
	public Collection<? extends GrantedAuthority> getAuthorities() {
		return List.of();
	}
}
