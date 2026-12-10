package com.trailrescue.api.operators;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import com.trailrescue.api.audit.AuditEventRepository;
import com.trailrescue.api.users.UserEntity;
import com.trailrescue.api.users.UserRepository;
import com.trailrescue.api.users.UserRole;
import com.trailrescue.api.users.UserStatus;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class OperatorAdminIntegrationTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private AuditEventRepository auditEventRepository;

	@Test
	void operatorCapabilitiesReadinessAndAdminApprovalAreAudited() throws Exception {
		String operatorAccessToken = registerOperator();

		String profile = mockMvc.perform(get("/v1/operator/profile")
						.header("Authorization", "Bearer " + operatorAccessToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.verificationStatus").value("PENDING"))
				.andExpect(jsonPath("$.readiness.missingRequirements").isArray())
				.andReturn()
				.getResponse()
				.getContentAsString();
		String operatorId = objectMapper.readTree(profile).get("id").asText();

		mockMvc.perform(put("/v1/operator/capabilities")
						.header("Authorization", "Bearer " + operatorAccessToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "capabilities": ["RECOVER_MOTORCYCLE", "HAS_WINCH", "HAS_TRAILER"],
								  "maxRecoveryDistanceKmFromTrailhead": 75,
								  "baseRateCentsPerHour": 18000,
								  "currency": "cad"
								}
								"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.currency").value("CAD"))
				.andExpect(jsonPath("$.readiness.capabilitiesComplete").value(true))
				.andExpect(jsonPath("$.readiness.readyToGoOnline").value(false));

		mockMvc.perform(put("/v1/operator/availability")
						.header("Authorization", "Bearer " + operatorAccessToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"status":"ONLINE"}
								"""))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("OPERATOR_NOT_READY"));

		String adminEmail = "admin-" + UUID.randomUUID() + "@example.com";
		UUID adminId = UUID.randomUUID();
		userRepository.save(new UserEntity(
				adminId,
				adminEmail,
				passwordEncoder.encode("correct horse battery staple"),
				null,
				"TrailRescue Admin",
				UserStatus.ACTIVE,
				Set.of(UserRole.ADMIN),
				Instant.now()));
		String adminAccessToken = login(adminEmail);

		String pendingOperators = mockMvc.perform(get("/v1/admin/operators")
						.header("Authorization", "Bearer " + adminAccessToken))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getContentAsString();
		boolean operatorIsPending = false;
		for (JsonNode pendingOperator : objectMapper.readTree(pendingOperators)) {
			if (operatorId.equals(pendingOperator.get("id").asText())) {
				operatorIsPending = true;
				break;
			}
		}
		assertThat(operatorIsPending).isTrue();

		mockMvc.perform(post("/v1/admin/operators/{operatorId}/decision", operatorId)
						.header("Authorization", "Bearer " + adminAccessToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"decision":"APPROVE","reason":"Documents verified"}
								"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.verificationStatus").value("APPROVED"));

		mockMvc.perform(get("/v1/operator/profile")
						.header("Authorization", "Bearer " + operatorAccessToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.readiness.approved").value(true))
				.andExpect(jsonPath("$.readiness.paymentsReady").value(false))
				.andExpect(jsonPath("$.readiness.missingRequirements[0]").value("PAYMENTS"));

		var auditEvents = auditEventRepository.findAllByEntityTypeAndEntityIdOrderByCreatedAtAsc(
				"OPERATOR", UUID.fromString(operatorId));
		assertThat(auditEvents).hasSize(1);
		assertThat(auditEvents.getFirst().getEventType()).isEqualTo("OPERATOR_APPROVED");
		assertThat(auditEvents.getFirst().getActorId()).isEqualTo(adminId);
		assertThat(auditEvents.getFirst().getMetadata()).containsEntry("reason", "Documents verified");
	}

	@Test
	void riderCannotUseOperatorOrAdminEndpoints() throws Exception {
		String riderAccessToken = registerRider();

		mockMvc.perform(get("/v1/operator/profile")
						.header("Authorization", "Bearer " + riderAccessToken))
				.andExpect(status().isForbidden());
		mockMvc.perform(get("/v1/admin/operators")
						.header("Authorization", "Bearer " + riderAccessToken))
				.andExpect(status().isForbidden());
	}

	private String registerOperator() throws Exception {
		String response = mockMvc.perform(post("/v1/auth/register")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "role": "OPERATOR",
								  "email": "operator-%s@example.com",
								  "password": "correct horse battery staple",
								  "fullName": "Alex Operator",
								  "phone": "+15195550123",
								  "businessName": "Backcountry Recovery",
								  "regionCode": "CA-ON"
								}
								""".formatted(UUID.randomUUID())))
				.andExpect(status().isCreated())
				.andReturn()
				.getResponse()
				.getContentAsString();
		return objectMapper.readTree(response).get("accessToken").asText();
	}

	private String registerRider() throws Exception {
		String response = mockMvc.perform(post("/v1/auth/register")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "role": "RIDER",
								  "email": "rider-%s@example.com",
								  "password": "correct horse battery staple",
								  "fullName": "Jamie Rider"
								}
								""".formatted(UUID.randomUUID())))
				.andExpect(status().isCreated())
				.andReturn()
				.getResponse()
				.getContentAsString();
		return objectMapper.readTree(response).get("accessToken").asText();
	}

	private String login(String email) throws Exception {
		String response = mockMvc.perform(post("/v1/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "email": "%s",
								  "password": "correct horse battery staple"
								}
								""".formatted(email)))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getContentAsString();
		JsonNode json = objectMapper.readTree(response);
		return json.get("accessToken").asText();
	}
}
