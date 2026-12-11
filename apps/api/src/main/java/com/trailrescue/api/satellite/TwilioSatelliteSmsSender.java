package com.trailrescue.api.satellite;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
@ConditionalOnProperty(name = "trailrescue.twilio.sms-provider", havingValue = "twilio")
public class TwilioSatelliteSmsSender implements SatelliteSmsSender {

	private static final String TWILIO_API_URL = "https://api.twilio.com";

	private final RestClient restClient;
	private final TwilioProperties properties;

	public TwilioSatelliteSmsSender(RestClient.Builder restClientBuilder, TwilioProperties properties) {
		this.properties = properties;
		requireConfigured(properties.accountSid(), "TRAILRESCUE_TWILIO_ACCOUNT_SID");
		requireConfigured(properties.authToken(), "TRAILRESCUE_TWILIO_AUTH_TOKEN");
		requireConfigured(properties.fromNumber(), "TRAILRESCUE_TWILIO_FROM_NUMBER");
		SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
		requestFactory.setConnectTimeout(properties.connectTimeout());
		requestFactory.setReadTimeout(properties.readTimeout());
		this.restClient = restClientBuilder
				.requestFactory(requestFactory)
				.baseUrl(TWILIO_API_URL)
				.defaultHeader("Authorization", "Basic " + basicAuth(properties.accountSid(), properties.authToken()))
				.build();
	}

	@Override
	public SmsSendResult send(SmsMessage message) {
		try {
			Map<String, Object> response = restClient.post()
					.uri("/2010-04-01/Accounts/{accountSid}/Messages.json", properties.accountSid())
					.contentType(MediaType.APPLICATION_FORM_URLENCODED)
					.accept(MediaType.APPLICATION_JSON)
					.body("From=%s&To=%s&Body=%s".formatted(
							encode(properties.fromNumber()), encode(message.to()), encode(message.body())))
					.retrieve()
					.body(new ParameterizedTypeReference<>() {
					});
			Object sid = response == null ? null : response.get("sid");
			if (!(sid instanceof String value) || value.isBlank()) {
				throw new SatelliteSmsDeliveryException("Twilio did not return a message SID.");
			}
			return new SmsSendResult(value);
		}
		catch (RestClientException exception) {
			throw new SatelliteSmsDeliveryException("Twilio satellite SMS delivery failed.", exception);
		}
	}

	private static String basicAuth(String accountSid, String authToken) {
		return Base64.getEncoder().encodeToString((accountSid + ":" + authToken)
				.getBytes(StandardCharsets.UTF_8));
	}

	private static String encode(String value) {
		return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8);
	}

	private static void requireConfigured(String value, String environmentVariable) {
		if (value == null || value.isBlank()) {
			throw new IllegalStateException(environmentVariable + " is required when using Twilio SMS delivery.");
		}
	}
}
