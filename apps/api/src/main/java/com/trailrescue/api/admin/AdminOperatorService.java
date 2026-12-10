package com.trailrescue.api.admin;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.trailrescue.api.admin.AdminOperatorController.AdminOperatorResponse;
import com.trailrescue.api.admin.AdminOperatorController.OperatorDecisionRequest;
import com.trailrescue.api.audit.AuditEventEntity;
import com.trailrescue.api.audit.AuditEventRepository;
import com.trailrescue.api.common.ApiException;
import com.trailrescue.api.operators.OperatorEntity;
import com.trailrescue.api.operators.OperatorRepository;
import com.trailrescue.api.operators.OperatorStatus;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminOperatorService {

	private final OperatorRepository operatorRepository;
	private final AuditEventRepository auditEventRepository;
	private final Clock clock = Clock.systemUTC();

	public AdminOperatorService(OperatorRepository operatorRepository, AuditEventRepository auditEventRepository) {
		this.operatorRepository = operatorRepository;
		this.auditEventRepository = auditEventRepository;
	}

	@Transactional(readOnly = true)
	public List<AdminOperatorResponse> list(OperatorStatus status) {
		return operatorRepository.findAllByVerificationStatusOrderByCreatedAtAsc(status)
				.stream()
				.map(this::response)
				.toList();
	}

	@Transactional
	public AdminOperatorResponse decide(UUID adminUserId, UUID operatorId, OperatorDecisionRequest request) {
		OperatorEntity operator = operatorRepository.findForUpdateById(operatorId)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "OPERATOR_NOT_FOUND",
						"Operator was not found."));
		if (operator.getVerificationStatus() != OperatorStatus.PENDING) {
			throw new ApiException(HttpStatus.CONFLICT, "OPERATOR_ALREADY_REVIEWED",
					"Operator has already been reviewed.");
		}
		if (request.decision() == OperatorDecision.REJECT
				&& (request.reason() == null || request.reason().isBlank())) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "REJECTION_REASON_REQUIRED",
					"A rejection reason is required.");
		}

		Instant now = clock.instant();
		OperatorStatus status = request.decision() == OperatorDecision.APPROVE
				? OperatorStatus.APPROVED
				: OperatorStatus.REJECTED;
		operator.review(status, now);
		auditEventRepository.save(new AuditEventEntity(
				UUID.randomUUID(),
				"OPERATOR_" + status.name(),
				"ADMIN",
				adminUserId,
				"OPERATOR",
				operator.getId(),
				Map.of("reason", request.reason() == null ? "" : request.reason().trim()),
				now));
		return response(operator);
	}

	private AdminOperatorResponse response(OperatorEntity operator) {
		return new AdminOperatorResponse(operator.getId(), operator.getUser().getEmail(), operator.getBusinessName(),
				operator.getContactName(), operator.getPhone(), operator.getRegionCode(),
				operator.getVerificationStatus());
	}
}
