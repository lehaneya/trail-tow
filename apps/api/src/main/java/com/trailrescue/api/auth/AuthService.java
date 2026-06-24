package com.trailrescue.api.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import com.trailrescue.api.auth.AuthController.AuthResponse;
import com.trailrescue.api.auth.AuthController.LoginRequest;
import com.trailrescue.api.auth.AuthController.RegisterRequest;
import com.trailrescue.api.auth.AuthController.UserResponse;
import com.trailrescue.api.common.ApiException;
import com.trailrescue.api.operators.OperatorEntity;
import com.trailrescue.api.operators.OperatorRepository;
import com.trailrescue.api.riders.RiderEntity;
import com.trailrescue.api.riders.RiderRepository;
import com.trailrescue.api.users.UserEntity;
import com.trailrescue.api.users.UserRepository;
import com.trailrescue.api.users.UserRole;
import com.trailrescue.api.users.UserStatus;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

	private static final Logger LOGGER = LoggerFactory.getLogger(AuthService.class);
	private static final SecureRandom SECURE_RANDOM = new SecureRandom();

	private final UserRepository userRepository;
	private final RiderRepository riderRepository;
	private final OperatorRepository operatorRepository;
	private final RefreshTokenRepository refreshTokenRepository;
	private final PasswordResetTokenRepository passwordResetTokenRepository;
	private final PasswordResetNotifier passwordResetNotifier;
	private final PasswordEncoder passwordEncoder;
	private final JwtEncoder jwtEncoder;
	private final AuthProperties properties;
	private final Clock clock;

	public AuthService(UserRepository userRepository, RiderRepository riderRepository,
			OperatorRepository operatorRepository, RefreshTokenRepository refreshTokenRepository,
			PasswordResetTokenRepository passwordResetTokenRepository, PasswordResetNotifier passwordResetNotifier,
			PasswordEncoder passwordEncoder, JwtEncoder jwtEncoder, AuthProperties properties) {
		this.userRepository = userRepository;
		this.riderRepository = riderRepository;
		this.operatorRepository = operatorRepository;
		this.refreshTokenRepository = refreshTokenRepository;
		this.passwordResetTokenRepository = passwordResetTokenRepository;
		this.passwordResetNotifier = passwordResetNotifier;
		this.passwordEncoder = passwordEncoder;
		this.jwtEncoder = jwtEncoder;
		this.properties = properties;
		this.clock = Clock.systemUTC();
	}

	@Transactional
	public AuthResponse register(RegisterRequest request) {
		if (request.role() == UserRole.ADMIN) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "ROLE_NOT_SELF_SERVICE",
					"Admin accounts cannot be created through public registration.");
		}

		String email = normalizeEmail(request.email());
		if (userRepository.existsByEmailIgnoreCase(email)) {
			throw new ApiException(HttpStatus.CONFLICT, "EMAIL_ALREADY_REGISTERED",
					"An account already exists for this email address.");
		}

		if (request.role() == UserRole.OPERATOR) {
			requireOperatorField(request.businessName(), "businessName");
			requireOperatorField(request.phone(), "phone");
			requireOperatorField(request.regionCode(), "regionCode");
		}

		Instant now = clock.instant();
		UserEntity user = new UserEntity(
				UUID.randomUUID(),
				email,
				passwordEncoder.encode(request.password()),
				trimToNull(request.phone()),
				request.fullName().trim(),
				UserStatus.ACTIVE,
				Set.of(request.role()),
				now);
		userRepository.save(user);

		if (request.role() == UserRole.RIDER) {
			riderRepository.save(new RiderEntity(UUID.randomUUID(), user, now));
		}
		else {
			operatorRepository.save(new OperatorEntity(
					UUID.randomUUID(),
					user,
					request.businessName().trim(),
					request.fullName().trim(),
					request.phone().trim(),
					request.regionCode().trim().toUpperCase(Locale.ROOT),
					now));
		}

		return issueSession(user, null);
	}

	@Transactional
	public AuthResponse login(LoginRequest request) {
		UserEntity user = userRepository.findByEmailIgnoreCase(normalizeEmail(request.email()))
				.orElseThrow(this::invalidCredentials);

		if (user.getStatus() != UserStatus.ACTIVE
				|| !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
			throw invalidCredentials();
		}

		return issueSession(user, null);
	}

	@Transactional
	public AuthResponse refresh(String rawRefreshToken) {
		Instant now = clock.instant();
		RefreshTokenEntity existing = refreshTokenRepository.findForUpdateByTokenHash(hashToken(rawRefreshToken))
				.orElseThrow(this::invalidRefreshToken);

		if (existing.getRevokedAt() != null || !existing.getExpiresAt().isAfter(now)
				|| existing.getUser().getStatus() != UserStatus.ACTIVE) {
			throw invalidRefreshToken();
		}

		return issueSession(existing.getUser(), existing);
	}

	@Transactional
	public void logout(String rawRefreshToken) {
		refreshTokenRepository.findForUpdateByTokenHash(hashToken(rawRefreshToken))
				.filter(token -> token.getRevokedAt() == null)
				.ifPresent(token -> token.revoke(clock.instant(), null));
	}

	@Transactional
	public void forgotPassword(String rawEmail) {
		userRepository.findByEmailIgnoreCase(normalizeEmail(rawEmail))
				.filter(user -> user.getStatus() == UserStatus.ACTIVE)
				.ifPresent(user -> {
					Instant now = clock.instant();
					String rawToken = newRefreshToken();
					PasswordResetTokenEntity token = passwordResetTokenRepository.save(new PasswordResetTokenEntity(
							UUID.randomUUID(),
							user,
							hashToken(rawToken),
							now.plus(Duration.ofHours(1)),
							now));
					try {
						passwordResetNotifier.sendPasswordReset(user, rawToken);
					}
					catch (PasswordResetDeliveryException exception) {
						passwordResetTokenRepository.delete(token);
						LOGGER.error("Password reset email delivery failed for user {}.", user.getId(), exception);
					}
				});
	}

	@Transactional
	public void resetPassword(String rawToken, String password) {
		Instant now = clock.instant();
		PasswordResetTokenEntity token = passwordResetTokenRepository.findForUpdateByTokenHash(hashToken(rawToken))
				.orElseThrow(this::invalidPasswordResetToken);
		if (token.getUsedAt() != null || !token.getExpiresAt().isAfter(now)
				|| token.getUser().getStatus() != UserStatus.ACTIVE) {
			throw invalidPasswordResetToken();
		}

		token.markUsed(now);
		token.getUser().changePassword(passwordEncoder.encode(password), now);
		refreshTokenRepository.findActiveForUpdateByUserId(token.getUser().getId())
				.forEach(refreshToken -> refreshToken.revoke(now, null));
	}

	private AuthResponse issueSession(UserEntity user, RefreshTokenEntity tokenToRotate) {
		Instant now = clock.instant();
		Instant accessExpiry = now.plus(properties.accessTokenTtl());
		String accessToken = jwtEncoder.encode(JwtEncoderParameters.from(
				JwsHeader.with(MacAlgorithm.HS256).build(),
				JwtClaimsSet.builder()
						.issuer(properties.issuer())
						.issuedAt(now)
						.expiresAt(accessExpiry)
						.subject(user.getId().toString())
						.claim("email", user.getEmail())
						.claim("roles", user.getRoles().stream().map(Enum::name).sorted().toList())
						.build()))
				.getTokenValue();

		String refreshToken = newRefreshToken();
		String refreshTokenHash = hashToken(refreshToken);
		if (tokenToRotate != null) {
			tokenToRotate.revoke(now, refreshTokenHash);
		}
		refreshTokenRepository.save(new RefreshTokenEntity(
				UUID.randomUUID(),
				user,
				refreshTokenHash,
				now.plus(properties.refreshTokenTtl()),
				now));

		List<UserRole> roles = user.getRoles().stream().sorted().toList();
		return new AuthResponse(
				accessToken,
				refreshToken,
				properties.accessTokenTtl().toSeconds(),
				new UserResponse(user.getId(), user.getEmail(), user.getFullName(), roles));
	}

	private void requireOperatorField(String value, String field) {
		if (trimToNull(value) == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "OPERATOR_PROFILE_INCOMPLETE",
					field + " is required for operator registration.");
		}
	}

	private ApiException invalidCredentials() {
		return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Email or password is incorrect.");
	}

	private ApiException invalidRefreshToken() {
		return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN",
				"Refresh token is invalid or expired.");
	}

	private ApiException invalidPasswordResetToken() {
		return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PASSWORD_RESET_TOKEN",
				"Password reset token is invalid or expired.");
	}

	private static String normalizeEmail(String email) {
		return email.trim().toLowerCase(Locale.ROOT);
	}

	private static String trimToNull(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		return value.trim();
	}

	private static String newRefreshToken() {
		byte[] value = new byte[32];
		SECURE_RANDOM.nextBytes(value);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
	}

	private static String hashToken(String rawToken) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256")
					.digest(rawToken.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		}
		catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is unavailable", exception);
		}
	}
}
