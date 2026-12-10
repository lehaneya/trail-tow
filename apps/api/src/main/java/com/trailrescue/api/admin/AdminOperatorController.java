package com.trailrescue.api.admin;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.trailrescue.api.operators.OperatorStatus;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/admin/operators")
public class AdminOperatorController {

	private final AdminOperatorService adminOperatorService;

	public AdminOperatorController(AdminOperatorService adminOperatorService) {
		this.adminOperatorService = adminOperatorService;
	}

	@GetMapping
	public List<AdminOperatorResponse> list(@RequestParam(defaultValue = "PENDING") OperatorStatus status) {
		return adminOperatorService.list(status);
	}

	@PostMapping("/{operatorId}/decision")
	public AdminOperatorResponse decide(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID operatorId,
			@Valid @RequestBody OperatorDecisionRequest request) {
		return adminOperatorService.decide(UUID.fromString(jwt.getSubject()), operatorId, request);
	}

	public record OperatorDecisionRequest(
			@NotNull OperatorDecision decision,
			@Size(max = 500) String reason) {
	}

	public record AdminOperatorResponse(
			UUID id,
			String email,
			String businessName,
			String contactName,
			String phone,
			String regionCode,
			OperatorStatus verificationStatus) {
	}
}
