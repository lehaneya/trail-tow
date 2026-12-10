package com.trailrescue.api.config;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {

	private static final int MIN_JWT_SECRET_BYTES = 32;
	private static final Set<String> DEVELOPMENT_PROFILES = Set.of("local", "test");
	private static final Set<String> UNSAFE_DEVELOPMENT_SECRETS = Set.of(
			"local-development-secret-change-before-deploying",
			"local-development-jwt-secret-for-explicit-local-profile-only",
			"test-secret-must-have-at-least-32-bytes");

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, JwtAuthenticationConverter jwtAuthenticationConverter)
			throws Exception {
		return http
				.csrf(csrf -> csrf.disable())
				.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests(authorize -> authorize
						.requestMatchers(
								"/actuator/health",
								"/actuator/info",
								"/v1/health",
								"/v1/auth/register",
								"/v1/auth/login",
								"/v1/auth/refresh",
								"/v1/auth/logout",
								"/v1/auth/forgot-password",
								"/v1/auth/reset-password",
								"/v1/webhooks/twilio/inbound-sms")
						.permitAll()
						.requestMatchers("/v1/rescue-requests").hasRole("RIDER")
						.requestMatchers("/v1/rider/**").hasRole("RIDER")
						.requestMatchers("/v1/operator/**").hasRole("OPERATOR")
						.requestMatchers("/v1/admin/**").hasRole("ADMIN")
						.anyRequest().authenticated())
				.oauth2ResourceServer(oauth2 -> oauth2
						.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)))
				.build();
	}

	@Bean
	SecretKey jwtSecretKey(@Value("${trailrescue.auth.jwt-secret:}") String secret, Environment environment) {
		String normalizedSecret = secret == null ? "" : secret.trim();
		boolean developmentProfile = hasDevelopmentProfile(environment);
		if (normalizedSecret.isEmpty()) {
			throw new IllegalStateException(
					"trailrescue.auth.jwt-secret must be provided through TRAILRESCUE_JWT_SECRET outside explicit local/test profiles");
		}
		if (!developmentProfile && UNSAFE_DEVELOPMENT_SECRETS.contains(normalizedSecret)) {
			throw new IllegalStateException(
					"trailrescue.auth.jwt-secret must not use a development default outside explicit local/test profiles");
		}
		if (!developmentProfile && isLowEntropyShape(normalizedSecret)) {
			throw new IllegalStateException(
					"trailrescue.auth.jwt-secret must be a high-entropy random value outside explicit local/test profiles");
		}
		byte[] keyBytes = normalizedSecret.getBytes(StandardCharsets.UTF_8);
		if (keyBytes.length < MIN_JWT_SECRET_BYTES) {
			throw new IllegalStateException("trailrescue.auth.jwt-secret must be at least 32 bytes");
		}
		return new SecretKeySpec(keyBytes, "HmacSHA256");
	}

	@Bean
	JwtEncoder jwtEncoder(SecretKey jwtSecretKey) {
		return NimbusJwtEncoder.withSecretKey(jwtSecretKey).algorithm(MacAlgorithm.HS256).build();
	}

	@Bean
	JwtDecoder jwtDecoder(SecretKey jwtSecretKey, @Value("${trailrescue.auth.issuer}") String issuer) {
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwtSecretKey)
				.macAlgorithm(MacAlgorithm.HS256)
				.build();
		decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(issuer));
		return decoder;
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}

	@Bean
	JwtAuthenticationConverter jwtAuthenticationConverter() {
		JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
		converter.setJwtGrantedAuthoritiesConverter(jwt -> {
			List<String> roles = jwt.getClaimAsStringList("roles");
			if (roles == null) {
				return List.of();
			}
			return roles.stream()
					.map(role -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + role))
					.toList();
		});
		return converter;
	}

	private static boolean hasDevelopmentProfile(Environment environment) {
		return Arrays.stream(environment.getActiveProfiles())
				.anyMatch(DEVELOPMENT_PROFILES::contains);
	}

	private static boolean isLowEntropyShape(String secret) {
		String lowerSecret = secret.toLowerCase();
		if (lowerSecret.contains("password") || lowerSecret.contains("secret") || lowerSecret.contains("change")
				|| lowerSecret.contains("local") || lowerSecret.contains("development")
				|| lowerSecret.contains("test")) {
			return true;
		}
		long distinctCharacters = secret.chars().distinct().count();
		if (distinctCharacters < 8) {
			return true;
		}
		return secret.chars().allMatch(character -> character == secret.charAt(0));
	}
}
