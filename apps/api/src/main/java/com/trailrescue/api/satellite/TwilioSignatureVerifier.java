package com.trailrescue.api.satellite;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;

@Component
public class TwilioSignatureVerifier {

	private final TwilioProperties properties;

	public TwilioSignatureVerifier(TwilioProperties properties) {
		this.properties = properties;
	}

	public boolean isValid(String url, MultiValueMap<String, String> parameters, String signature) {
		String authToken = properties.authToken();
		if (authToken == null || authToken.isBlank() || signature == null || signature.isBlank()) {
			return false;
		}
		String expected = sign(url, parameters, authToken);
		return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
				signature.getBytes(StandardCharsets.UTF_8));
	}

	static String sign(String url, MultiValueMap<String, String> parameters, String authToken) {
		StringBuilder data = new StringBuilder(url);
		parameters.entrySet().stream()
				.sorted(Map.Entry.comparingByKey())
				.forEach(entry -> {
					List<String> values = entry.getValue();
					if (values == null || values.isEmpty()) {
						data.append(entry.getKey());
						return;
					}
					values.stream().sorted(Comparator.naturalOrder())
							.forEach(value -> data.append(entry.getKey()).append(value));
				});
		try {
			Mac mac = Mac.getInstance("HmacSHA1");
			mac.init(new SecretKeySpec(authToken.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
			return Base64.getEncoder().encodeToString(mac.doFinal(data.toString().getBytes(StandardCharsets.UTF_8)));
		}
		catch (Exception exception) {
			throw new IllegalStateException("Unable to verify Twilio signature.", exception);
		}
	}
}
