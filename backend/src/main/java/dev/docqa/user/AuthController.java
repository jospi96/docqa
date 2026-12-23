package dev.docqa.user;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Login e logout sono gestiti da Spring Security, vedi {@link SecurityConfig}. */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

	/** username è null se nessuno ha fatto l'accesso. */
	public record SessionInfo(String username, boolean registrationOpen, boolean firstUser) {
	}

	public record RegisterRequest(String username, String password) {
	}

	private final UserService users;

	public AuthController(UserService users) {
		this.users = users;
	}

	@GetMapping("/me")
	public SessionInfo me(@AuthenticationPrincipal AppUser user) {
		return new SessionInfo(user == null ? null : user.getUsername(), users.isRegistrationOpen(), !users.hasUsers());
	}

	@PostMapping("/register")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void register(@RequestBody RegisterRequest request) {
		users.register(request.username(), request.password());
	}
}
