package com.trailrescue.api.satellite;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.util.LinkedMultiValueMap;

class TwilioSignatureVerifierTests {

	@Test
	void validatesSignedFormPayloadAndRejectsTampering() {
		LinkedMultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("From", "+15195550123");
		form.add("To", "+15558675309");
		form.add("Body", "SOS 43.4516, -80.4925");
		form.add("MessageSid", "SM123");
		String url = "https://api.trailrescue.test/v1/webhooks/twilio/inbound-sms";
		String signature = TwilioSignatureVerifier.sign(url, form, "auth-token");

		TwilioSignatureVerifier verifier = new TwilioSignatureVerifier(
				new TwilioProperties("logging", null, "auth-token", null));

		assertThat(verifier.isValid(url, form, signature)).isTrue();

		form.set("Body", "SOS 43.4517, -80.4925");
		assertThat(verifier.isValid(url, form, signature)).isFalse();
		assertThat(new TwilioSignatureVerifier(new TwilioProperties("logging", null, "", null))
				.isValid(url, form, signature)).isFalse();
	}
}
