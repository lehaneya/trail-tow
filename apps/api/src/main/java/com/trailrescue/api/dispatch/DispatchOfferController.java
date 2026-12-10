package com.trailrescue.api.dispatch;

import java.time.Instant;
import java.util.UUID;

import com.trailrescue.api.jobs.JobView;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/operator/job-offers")
public class DispatchOfferController {

	private final DispatchOfferService service;

	public DispatchOfferController(DispatchOfferService service) {
		this.service = service;
	}

	@GetMapping("/current")
	public ResponseEntity<OfferResponse> current(@AuthenticationPrincipal Jwt jwt) {
		return service.current(userId(jwt))
				.map(ResponseEntity::ok)
				.orElseGet(() -> ResponseEntity.noContent().build());
	}

	@PostMapping("/{offerId}/accept")
	public OfferResponse accept(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID offerId) {
		return service.accept(userId(jwt), offerId);
	}

	@PostMapping("/{offerId}/decline")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void decline(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID offerId,
			@Valid @RequestBody DeclineRequest request) {
		service.decline(userId(jwt), offerId, request.reason());
	}

	private static UUID userId(Jwt jwt) {
		return UUID.fromString(jwt.getSubject());
	}

	public record DeclineRequest(@NotBlank @Size(max = 80) String reason) {
	}

	public record OfferResponse(UUID offerId, int distanceMeters, Instant sentAt, Instant expiresAt, JobView job) {
	}
}
