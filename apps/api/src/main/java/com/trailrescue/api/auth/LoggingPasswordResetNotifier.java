package com.trailrescue.api.auth;

import com.trailrescue.api.users.UserEntity;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "trailrescue.email.provider", havingValue = "logging", matchIfMissing = true)
public class LoggingPasswordResetNotifier implements PasswordResetNotifier {

	private static final Logger LOGGER = LoggerFactory.getLogger(LoggingPasswordResetNotifier.class);

	@Override
	public void sendPasswordReset(UserEntity user, String rawToken) {
		LOGGER.info("Password reset requested for {}. Development reset token: {}", user.getEmail(), rawToken);
	}
}
