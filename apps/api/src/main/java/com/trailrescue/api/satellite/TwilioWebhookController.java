package com.trailrescue.api.satellite;

import jakarta.servlet.http.HttpServletRequest;

import com.trailrescue.api.common.ApiException;

import org.springframework.http.HttpStatus;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TwilioWebhookController {

	private final TwilioSignatureVerifier signatureVerifier;
	private final SatelliteMessageService satelliteMessageService;

	public TwilioWebhookController(TwilioSignatureVerifier signatureVerifier,
			SatelliteMessageService satelliteMessageService) {
		this.signatureVerifier = signatureVerifier;
		this.satelliteMessageService = satelliteMessageService;
	}

	@PostMapping(path = "/v1/webhooks/twilio/inbound-sms",
			consumes = "application/x-www-form-urlencoded")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void inboundSms(HttpServletRequest request,
			@RequestHeader(name = "X-Twilio-Signature", required = false) String signature,
			@RequestParam MultiValueMap<String, String> form) {
		if (!signatureVerifier.isValid(requestUrl(request), form, signature)) {
			throw new ApiException(HttpStatus.FORBIDDEN, "TWILIO_SIGNATURE_INVALID",
					"Twilio signature is invalid.");
		}
		satelliteMessageService.receiveTwilioSms(form);
	}

	private static String requestUrl(HttpServletRequest request) {
		StringBuilder url = new StringBuilder(request.getRequestURL());
		if (request.getQueryString() != null && !request.getQueryString().isBlank()) {
			url.append('?').append(request.getQueryString());
		}
		return url.toString();
	}
}
