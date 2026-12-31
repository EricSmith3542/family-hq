package org.familyhq.identity;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

	@Bean
	SecurityFilterChain security(HttpSecurity http) throws Exception {
		return http
				.authorizeHttpRequests(requests -> requests
						.requestMatchers("/actuator/health/**", "/internal/public-keys").permitAll()
						.requestMatchers(HttpMethod.POST, "/api/session/sign-in", "/api/session/token").permitAll()
						.requestMatchers("/error").permitAll()
						.requestMatchers("/api/**").authenticated()
						.anyRequest().denyAll())
				.oauth2ResourceServer(server -> server.jwt(Customizer.withDefaults()))
				.sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				// Safe without: requests prove who they are with a header, which other
				// websites cannot add. The cookie works only for /api/session, and browsers
				// do not send it with requests from other websites (SameSite=Strict).
				.csrf(AbstractHttpConfigurer::disable)
				.build();
	}

}
