package com.trailrescue.api.auth;

import java.util.LinkedHashMap;
import java.util.Map;

import com.trailrescue.api.users.UserEntity;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

@Component
@ConditionalOnProperty(name = "trailrescue.email.provider", havingValue = "postmark")
public class PostmarkPasswordResetNotifier implements PasswordResetNotifier {

	private static final String POSTMARK_API_URL = "https://api.postmarkapp.com";

	private final RestClient restClient;
	private final EmailProperties properties;

	public PostmarkPasswordResetNotifier(RestClient.Builder restClientBuilder, EmailProperties properties) {
		this.properties = properties;
		requireConfigured(properties.postmarkServerToken(), "TRAILRESCUE_POSTMARK_SERVER_TOKEN");
		requireConfigured(properties.from(), "TRAILRESCUE_EMAIL_FROM");
		requireConfigured(properties.passwordResetUrl(), "TRAILRESCUE_PASSWORD_RESET_URL");
		requireConfigured(properties.messageStream(), "TRAILRESCUE_EMAIL_MESSAGE_STREAM");
		this.restClient = restClientBuilder
				.baseUrl(POSTMARK_API_URL)
				.defaultHeader("X-Postmark-Server-Token", properties.postmarkServerToken())
				.build();
	}

	@Override
	public void sendPasswordReset(UserEntity user, String rawToken) {
		String resetUrl = UriComponentsBuilder.fromUriString(properties.passwordResetUrl())
				.queryParam("token", rawToken)
				.build()
				.encode()
				.toUriString();

		Map<String, Object> request = new LinkedHashMap<>();
		request.put("From", properties.from());
		request.put("To", user.getEmail());
		request.put("Subject", "Reset your TrailRescue password");
		request.put("TextBody", """
				A password reset was requested for your TrailRescue account.

				Reset your password using this link:
				%s

				This link expires in one hour. If you did not request a password reset, you can ignore this email.
				""".formatted(resetUrl));
		request.put("Tag", "password-reset");
		request.put("TrackOpens", false);
		request.put("TrackLinks", "None");
		request.put("MessageStream", properties.messageStream());

		try {
			Map<String, Object> response = restClient.post()
					.uri("/email")
					.contentType(MediaType.APPLICATION_JSON)
					.accept(MediaType.APPLICATION_JSON)
					.body(request)
					.retrieve()
					.body(new ParameterizedTypeReference<>() {
					});

			Object errorCode = response == null ? null : response.get("ErrorCode");
			if (!(errorCode instanceof Number number) || number.intValue() != 0) {
				Object message = response == null ? null : response.get("Message");
				throw new PasswordResetDeliveryException(
						"Postmark rejected the password reset email: " + String.valueOf(message));
			}
		}
		catch (RestClientException exception) {
			throw new PasswordResetDeliveryException("Postmark password reset delivery failed.", exception);
		}
	}

	private static void requireConfigured(String value, String environmentVariable) {
		if (value == null || value.isBlank()) {
			throw new IllegalStateException(environmentVariable + " is required when using Postmark email delivery.");
		}
	}
}
