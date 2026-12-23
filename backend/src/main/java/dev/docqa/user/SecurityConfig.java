package dev.docqa.user;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

/**
 * Accesso con sessione e cookie. La pagina è pubblica, i dati sotto /api richiedono il login.
 */
@Configuration
public class SecurityConfig {

	static final String LOGIN_URL = "/api/auth/login";

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, LoginLimiter limiter) throws Exception {
		// Con il nome a null il token viene caricato subito, così il cookie c'è già alla prima richiesta.
		CsrfTokenRequestAttributeHandler csrfHandler = new CsrfTokenRequestAttributeHandler();
		csrfHandler.setCsrfRequestAttributeName(null);

		http.authorizeHttpRequests(requests -> requests
				.requestMatchers("/api/auth/**").permitAll()
				.requestMatchers("/api/**").authenticated()
				.anyRequest().permitAll());
		http.csrf(csrf -> csrf
				.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
				.csrfTokenRequestHandler(csrfHandler));
		http.formLogin(login -> login
				.loginProcessingUrl(LOGIN_URL)
				.successHandler((request, response, authentication) -> {
					limiter.succeeded(request.getRemoteAddr());
					response.setStatus(204);
				})
				.failureHandler((request, response, exception) -> {
					limiter.failed(request.getRemoteAddr());
					response.setStatus(401);
				}));
		http.addFilterBefore(new LoginLimitFilter(limiter), UsernamePasswordAuthenticationFilter.class);
		http.logout(logout -> logout
				.logoutUrl("/api/auth/logout")
				.logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)));
		http.exceptionHandling(errors -> errors
				.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)));
		return http.build();
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		return PasswordEncoderFactories.createDelegatingPasswordEncoder();
	}
}
