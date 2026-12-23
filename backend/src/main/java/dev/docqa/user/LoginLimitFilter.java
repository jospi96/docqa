package dev.docqa.user;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.web.filter.OncePerRequestFilter;

/** Respinge i tentativi di accesso degli indirizzi bloccati prima ancora di controllare la password. */
class LoginLimitFilter extends OncePerRequestFilter {

	private final LoginLimiter limiter;

	LoginLimitFilter(LoginLimiter limiter) {
		this.limiter = limiter;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		if (SecurityConfig.LOGIN_URL.equals(request.getRequestURI()) && limiter.isBlocked(request.getRemoteAddr())) {
			response.setStatus(429);
			response.setContentType("application/json");
			response.setCharacterEncoding(StandardCharsets.UTF_8.name());
			response.getWriter().write("{\"message\":\"Troppi tentativi sbagliati: riprova tra 15 minuti\"}");
			return;
		}
		chain.doFilter(request, response);
	}
}
