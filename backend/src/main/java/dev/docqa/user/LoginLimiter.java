package dev.docqa.user;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Blocca per un quarto d'ora l'indirizzo che sbaglia l'accesso troppe volte di seguito. */
@Component
public class LoginLimiter {

	static final int MAX_FAILURES = 5;
	static final Duration WINDOW = Duration.ofMinutes(15);

	private static final int CLEANUP_THRESHOLD = 1000;

	private record Failures(int count, Instant expiresAt) {
	}

	private final Map<String, Failures> failures = new ConcurrentHashMap<>();
	private final Clock clock;

	@Autowired
	public LoginLimiter() {
		this(Clock.systemUTC());
	}

	LoginLimiter(Clock clock) {
		this.clock = clock;
	}

	public boolean isBlocked(String address) {
		Failures current = failures.get(address);
		return current != null && current.count() >= MAX_FAILURES && clock.instant().isBefore(current.expiresAt());
	}

	public void failed(String address) {
		Instant now = clock.instant();
		if (failures.size() > CLEANUP_THRESHOLD) {
			failures.values().removeIf(f -> !now.isBefore(f.expiresAt()));
		}
		failures.merge(address, new Failures(1, now.plus(WINDOW)), (old, first) -> now.isBefore(old.expiresAt())
				? new Failures(old.count() + 1, now.plus(WINDOW))
				: first);
	}

	public void succeeded(String address) {
		failures.remove(address);
	}
}
