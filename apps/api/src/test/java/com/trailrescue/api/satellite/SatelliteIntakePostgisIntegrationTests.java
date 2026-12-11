package com.trailrescue.api.satellite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.trailrescue.api.dispatch.DispatchCoordinator;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.LinkedMultiValueMap;

@SpringBootTest(properties = "trailrescue.dispatch.scheduler-delay=60000")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TRAILRESCUE_POSTGIS_TEST_URL", matches = ".+")
@Import(SatelliteIntakePostgisIntegrationTests.SmsTestConfiguration.class)
class SatelliteIntakePostgisIntegrationTests {

	@DynamicPropertySource
	static void databaseProperties(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", () -> System.getenv("TRAILRESCUE_POSTGIS_TEST_URL"));
		registry.add("spring.datasource.username",
				() -> System.getenv().getOrDefault("TRAILRESCUE_POSTGIS_TEST_USERNAME", "trailrescue"));
		registry.add("spring.datasource.password",
				() -> System.getenv().getOrDefault("TRAILRESCUE_POSTGIS_TEST_PASSWORD", "trailrescue"));
		registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
		registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
		registry.add("spring.flyway.enabled", () -> "true");
	}

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	DispatchCoordinator coordinator;

	@Autowired
	SatelliteConfirmationService confirmationService;

	@Autowired
	PlatformTransactionManager transactionManager;

	@BeforeEach
	void cleanDatabase() {
		jdbc.execute("""
				truncate table audit_events, password_reset_tokens, refresh_tokens, dispatch_escalations,
				    dispatch_attempts, dispatch_offers, notifications, satellite_messages, job_status_history, jobs,
				    operator_locations, operator_service_zones, operator_capabilities, operators,
				    rider_vehicles, riders, user_roles, users restart identity cascade
				""");
	}

	@Test
	void validTwilioFixtureCreatesOneSatelliteJobAndDeduplicatesMessageSid() throws Exception {
		LinkedMultiValueMap<String, String> form = twilioForm("SMVALID",
				"TrailRescue SOS https://maps.example.test/?lat=43.4516&lon=-80.4925");
		String signature = signature(form);

		performWebhook(form, signature).andExpect(status().isNoContent());
		performWebhook(form, signature).andExpect(status().isNoContent());

		assertThat(jdbc.queryForObject("select count(*) from satellite_messages", Integer.class)).isEqualTo(1);
		assertThat(jdbc.queryForObject("select count(*) from jobs", Integer.class)).isEqualTo(1);
		assertThat(jdbc.queryForObject("select origin from jobs", String.class)).isEqualTo("SATELLITE_SMS");
		assertThat(jdbc.queryForObject("select vehicle_type from jobs", String.class)).isEqualTo("OTHER");
		assertThat(jdbc.queryForObject("select parse_status from satellite_messages", String.class))
				.isEqualTo("PARSED");
		assertThat(jdbc.queryForObject("""
				select round(st_y(parsed_location::geometry)::numeric, 4)::text || ',' ||
				       round(st_x(parsed_location::geometry)::numeric, 4)::text
				from satellite_messages
				""", String.class)).isEqualTo("43.4516,-80.4925");
		assertThat(jdbc.queryForObject("select count(*) from job_status_history where to_status = 'REQUESTED'",
				Integer.class)).isEqualTo(1);
		assertThat(jdbc.queryForObject("select count(*) from dispatch_attempts", Integer.class)).isZero();
	}

	@Test
	void satelliteJobWaitsForAdminDispatchConfirmationThenOffersOnlyFullyEquipped() throws Exception {
		// Partially equipped operator is closer, so it would win if capabilities were matched loosely.
		UUID partialUserId = insertReadyOperator(43.4517, -80.4926,
				"RECOVER_MOTORCYCLE", "RECOVER_ATV", "RECOVER_UTV", "HAS_WINCH");
		UUID fullUserId = insertReadyOperator(43.45, -80.49,
				"RECOVER_MOTORCYCLE", "RECOVER_ATV", "RECOVER_UTV", "RECOVER_FOUR_BY_FOUR", "HAS_WINCH");
		UUID jobId = receiveValidSatelliteJob("SMDISPATCH", "+15195550123");

		// No automatic dispatch for unverified satellite senders.
		assertThat(jdbc.queryForObject("select count(*) from dispatch_attempts", Integer.class)).isZero();
		coordinator.processDueAttempts();
		assertThat(jdbc.queryForObject("select status from jobs where id = ?", String.class, jobId))
				.isEqualTo("REQUESTED");
		assertThat(jdbc.queryForObject("select count(*) from dispatch_offers", Integer.class)).isZero();

		mockMvc.perform(get("/v1/admin/jobs").param("awaitingDispatch", "true").with(adminJwt()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].jobId").value(jobId.toString()))
				.andExpect(jsonPath("$[0].awaitingDispatchConfirmation").value(true));
		mockMvc.perform(post("/v1/admin/jobs/{jobId}/dispatch", jobId).with(operatorJwt(fullUserId)))
				.andExpect(status().isForbidden());

		mockMvc.perform(post("/v1/admin/jobs/{jobId}/dispatch", jobId).with(adminJwt()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("REQUESTED"))
				.andExpect(jsonPath("$.vehicleType").value("OTHER"))
				.andExpect(jsonPath("$.awaitingDispatchConfirmation").value(false));
		mockMvc.perform(post("/v1/admin/jobs/{jobId}/dispatch", jobId).with(adminJwt()))
				.andExpect(status().isOk());
		assertThat(jdbc.queryForObject("select count(*) from dispatch_attempts where job_id = ?",
				Integer.class, jobId)).isEqualTo(1);
		assertThat(jdbc.queryForObject("""
				select count(*) from audit_events
				where event_type = 'ADMIN_DISPATCH_CONFIRMED' and entity_id = ? and actor_type = 'ADMIN'
				  and metadata->>'vehicleType' = 'OTHER' and metadata->>'origin' = 'SATELLITE_SMS'
				""", Integer.class, jobId)).isEqualTo(1);
		mockMvc.perform(get("/v1/admin/jobs").param("awaitingDispatch", "true").with(adminJwt()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(0));

		coordinator.processDueAttempts();
		assertThat(jdbc.queryForObject("select status from jobs where id = ?", String.class, jobId))
				.isEqualTo("OFFERED");
		assertThat(offerCount(jobId, partialUserId)).isZero();
		UUID offerId = sentOffer(jobId, fullUserId);

		mockMvc.perform(post("/v1/operator/job-offers/{offerId}/accept", offerId).with(operatorJwt(fullUserId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.job.status").value("ACCEPTED"))
				.andExpect(jsonPath("$.job.riderContact.phone").value(Matchers.nullValue()));
		assertThat(jdbc.queryForObject("""
				select count(*) from notifications
				where job_id = ? and template = 'SATELLITE_OPERATOR_ACCEPTED' and status = 'SENT'
				""", Integer.class, jobId)).isEqualTo(1);

		// Once dispatched, confirmation is no longer allowed.
		mockMvc.perform(post("/v1/admin/jobs/{jobId}/dispatch", jobId).with(adminJwt()))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("JOB_INVALID_STATE"));

		// Satellite jobs (no rider) progress through completion and release the operator.
		for (String step : List.of("en-route", "arrived", "complete")) {
			mockMvc.perform(post("/v1/operator/jobs/{jobId}/" + step, jobId).with(operatorJwt(fullUserId)))
					.andExpect(status().isOk());
		}
		assertThat(jdbc.queryForObject("select status from jobs where id = ?", String.class, jobId))
				.isEqualTo("COMPLETED");
		assertThat(availability(fullUserId)).isEqualTo("ONLINE");
	}

	@Test
	void adminDispatchOverrideUsesSpecificCapabilitiesAndUnconfirmedJobsEscalateOnlyAfterConfirmation()
			throws Exception {
		UUID motorcycleUserId = insertReadyOperator(43.45, -80.49, "RECOVER_MOTORCYCLE");
		UUID jobId = receiveValidSatelliteJob("SMOVERRIDE", "+15195550123");

		mockMvc.perform(post("/v1/admin/jobs/{jobId}/dispatch", jobId)
						.with(adminJwt())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"vehicleType\":\"MOTORCYCLE\",\"situationType\":\"MECHANICAL_BREAKDOWN\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.vehicleType").value("MOTORCYCLE"))
				.andExpect(jsonPath("$.situationType").value("MECHANICAL_BREAKDOWN"));
		coordinator.processDueAttempts();
		assertThat(offerCount(jobId, motorcycleUserId)).isEqualTo(1);
		mockMvc.perform(post("/v1/admin/jobs/{jobId}/dispatch", UUID.randomUUID()).with(adminJwt()))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
	}

	@Test
	void confirmedSatelliteJobWithOnlyPartiallyEquippedOperatorsEscalatesAtDeadline() throws Exception {
		insertReadyOperator(43.45, -80.49, "RECOVER_MOTORCYCLE", "HAS_WINCH");
		UUID jobId = receiveValidSatelliteJob("SMPARTIAL", "+15195550123");
		mockMvc.perform(post("/v1/admin/jobs/{jobId}/dispatch", jobId).with(adminJwt()))
				.andExpect(status().isOk());

		coordinator.processDueAttempts();
		assertThat(jdbc.queryForObject("select count(*) from dispatch_offers", Integer.class)).isZero();
		assertThat(jdbc.queryForObject("select status from jobs where id = ?", String.class, jobId))
				.isEqualTo("DISPATCHING");

		jdbc.update("""
				update dispatch_attempts
				set deadline_at = now() - interval '1 second', next_action_at = now() - interval '1 second'
				where job_id = ?
				""", jobId);
		coordinator.processDueAttempts();
		assertThat(jdbc.queryForObject("select status from jobs where id = ?", String.class, jobId))
				.isEqualTo("NO_OPERATOR_AVAILABLE");
		assertThat(jdbc.queryForObject("""
				select count(*) from dispatch_escalations
				where job_id = ? and escalation_type = 'NO_OPERATOR_AVAILABLE'
				""", Integer.class, jobId)).isEqualTo(1);
		assertThat(jdbc.queryForObject("select count(*) from dispatch_offers", Integer.class)).isZero();
	}

	@Test
	void senderWithOpenJobIsHeldForAdminReviewWithoutCreatingAnotherJob() throws Exception {
		receiveValidSatelliteJob("SMOPEN1", "+15195550123");
		LinkedMultiValueMap<String, String> second = twilioForm("SMOPEN2",
				"TrailRescue SOS https://maps.example.test/?lat=43.5&lon=-80.5");
		performWebhook(second, signature(second)).andExpect(status().isNoContent());

		assertThat(jdbc.queryForObject("select count(*) from jobs", Integer.class)).isEqualTo(1);
		assertThat(jdbc.queryForObject("select count(*) from satellite_messages", Integer.class)).isEqualTo(2);
		assertThat(jdbc.queryForObject("""
				select parse_status || ':' || parse_error from satellite_messages where provider_message_id = 'SMOPEN2'
				""", String.class)).isEqualTo("HELD:SENDER_HAS_OPEN_JOB");
		assertThat(jdbc.queryForObject("""
				select count(*) from audit_events
				where event_type = 'SATELLITE_MESSAGE_HELD' and metadata->>'reason' = 'SENDER_HAS_OPEN_JOB'
				""", Integer.class)).isEqualTo(1);
		mockMvc.perform(get("/v1/admin/satellite-messages").param("status", "HELD").with(adminJwt()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].parseError").value("SENDER_HAS_OPEN_JOB"));

		// A different sender is unaffected.
		receiveValidSatelliteJob("SMOTHER", "+15195550124");
		assertThat(jdbc.queryForObject("select count(*) from jobs", Integer.class)).isEqualTo(2);
	}

	@Test
	void senderOverHourlyMessageLimitIsHeldAndAdminCanStillCreateJob() throws Exception {
		for (int i = 0; i < 10; i++) {
			LinkedMultiValueMap<String, String> noise = twilioForm("SMNOISE" + i, "no coordinates here " + i);
			performWebhook(noise, signature(noise)).andExpect(status().isNoContent());
		}
		LinkedMultiValueMap<String, String> form = twilioForm("SMLIMITED",
				"TrailRescue SOS https://maps.example.test/?lat=43.4516&lon=-80.4925");
		performWebhook(form, signature(form)).andExpect(status().isNoContent());

		assertThat(jdbc.queryForObject("select count(*) from jobs", Integer.class)).isZero();
		assertThat(jdbc.queryForObject("""
				select parse_status || ':' || parse_error from satellite_messages where provider_message_id = 'SMLIMITED'
				""", String.class)).isEqualTo("HELD:RATE_LIMITED");
		assertThat(jdbc.queryForObject("""
				select count(*) from audit_events
				where event_type = 'SATELLITE_MESSAGE_HELD' and metadata->>'reason' = 'RATE_LIMITED'
				""", Integer.class)).isEqualTo(1);
		assertThat(jdbc.queryForObject("""
				select count(*) from audit_events
				where event_type = 'SATELLITE_MESSAGE_HELD' and metadata::text like '%1519555%'
				""", Integer.class)).as("no phone numbers in audit metadata").isZero();

		UUID messageId = jdbc.queryForObject(
				"select id from satellite_messages where provider_message_id = 'SMLIMITED'", UUID.class);
		mockMvc.perform(post("/v1/admin/satellite-messages/{messageId}/create-job", messageId)
						.with(adminJwt())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"latitude":43.4516,"longitude":-80.4925,"vehicleType":"OTHER","situationType":"OTHER"}
								"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.jobId").isNotEmpty());
		assertThat(jdbc.queryForObject("select count(*) from dispatch_attempts", Integer.class)).isZero();
	}

	@Test
	void operatorCancellingSatelliteJobEscalatesAndTextsSender() throws Exception {
		UUID operatorUserId = insertReadyOperator(43.45, -80.49,
				"RECOVER_MOTORCYCLE", "RECOVER_ATV", "RECOVER_UTV", "RECOVER_FOUR_BY_FOUR", "HAS_WINCH");
		UUID jobId = acceptedSatelliteJob("SMCANCEL", "+15195550123", operatorUserId);
		mockMvc.perform(post("/v1/operator/jobs/{jobId}/en-route", jobId).with(operatorJwt(operatorUserId)))
				.andExpect(status().isOk());

		cancelAsOperator(jobId, operatorUserId);
		cancelAsOperator(jobId, operatorUserId);

		assertThat(availability(operatorUserId)).isEqualTo("ONLINE");
		assertThat(jdbc.queryForObject("""
				select count(*) from dispatch_escalations
				where job_id = ? and escalation_type = 'OPERATOR_CANCELLED_SATELLITE' and status = 'OPEN'
				""", Integer.class, jobId)).isEqualTo(1);
		assertThat(jdbc.queryForObject("""
				select count(*) from notifications
				where job_id = ? and template = 'SATELLITE_OPERATOR_CANCELLED' and status = 'SENT'
				  and recipient = '+15195550123'
				""", Integer.class, jobId)).isEqualTo(1);
		String body = jdbc.queryForObject("""
				select body from notifications where job_id = ? and template = 'SATELLITE_OPERATOR_CANCELLED'
				""", String.class, jobId);
		assertThat(body).hasSizeLessThanOrEqualTo(160).contains("TrailRescue:").contains("cancelled")
				.contains("Dispatch is arranging other help").contains("SOS");
	}

	@Test
	void failedCancellationSmsCreatesAdminEscalation() throws Exception {
		UUID operatorUserId = insertReadyOperator(43.45, -80.49,
				"RECOVER_MOTORCYCLE", "RECOVER_ATV", "RECOVER_UTV", "RECOVER_FOUR_BY_FOUR", "HAS_WINCH");
		UUID jobId = acceptedSatelliteJob("SMCANCELFAIL", "+15195550999", operatorUserId);

		cancelAsOperator(jobId, operatorUserId);

		assertThat(jdbc.queryForObject("""
				select count(*) from notifications
				where job_id = ? and template = 'SATELLITE_OPERATOR_CANCELLED' and status = 'FAILED'
				""", Integer.class, jobId)).isEqualTo(1);
		assertThat(jdbc.queryForObject("""
				select count(*) from dispatch_escalations
				where job_id = ? and escalation_type in ('OPERATOR_CANCELLED_SATELLITE', 'SATELLITE_CANCELLATION_SMS_FAILED')
				""", Integer.class, jobId)).isEqualTo(2);
		assertThat(jdbc.queryForObject("select status from jobs where id = ?", String.class, jobId))
				.isEqualTo("CANCELLED");
	}

	@Test
	void adminCanCancelAnyNonTerminalJobWithAuditAndReleaseOperatorOnce() throws Exception {
		UUID requestedJobId = receiveValidSatelliteJob("SMADMINCANCEL1", "+15195550123");
		mockMvc.perform(post("/v1/admin/jobs/{jobId}/cancel", requestedJobId)
						.with(adminJwt())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		mockMvc.perform(post("/v1/admin/jobs/{jobId}/cancel", requestedJobId)
						.with(adminJwt())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reason\":\"DUPLICATE_REQUEST\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CANCELLED"))
				.andExpect(jsonPath("$.cancellationReason").value("DUPLICATE_REQUEST"));
		mockMvc.perform(post("/v1/admin/jobs/{jobId}/dispatch", requestedJobId).with(adminJwt()))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("JOB_INVALID_STATE"));

		UUID operatorUserId = insertReadyOperator(43.45, -80.49,
				"RECOVER_MOTORCYCLE", "RECOVER_ATV", "RECOVER_UTV", "RECOVER_FOUR_BY_FOUR", "HAS_WINCH");
		UUID acceptedJobId = acceptedSatelliteJob("SMADMINCANCEL2", "+15195550124", operatorUserId);
		for (int i = 0; i < 2; i++) {
			mockMvc.perform(post("/v1/admin/jobs/{jobId}/cancel", acceptedJobId)
							.with(adminJwt())
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"reason\":\"SUPPORT_RESOLVED\"}"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.status").value("CANCELLED"));
		}
		assertThat(availability(operatorUserId)).isEqualTo("ONLINE");
		assertThat(jdbc.queryForObject("""
				select count(*) from job_status_history
				where job_id = ? and to_status = 'CANCELLED' and actor_type = 'ADMIN' and from_status = 'ACCEPTED'
				""", Integer.class, acceptedJobId)).isEqualTo(1);
		assertThat(jdbc.queryForObject("""
				select count(*) from audit_events
				where event_type = 'ADMIN_JOB_CANCELLED' and entity_id = ? and metadata->>'fromStatus' = 'ACCEPTED'
				""", Integer.class, acceptedJobId)).isEqualTo(1);
		assertThat(jdbc.queryForObject("""
				select count(*) from audit_events where event_type = 'OPERATOR_RELEASED' and metadata->>'jobId' = ?
				""", Integer.class, acceptedJobId.toString())).isEqualTo(1);
		assertThat(jdbc.queryForObject("""
				select count(*) from notifications where template = 'SATELLITE_OPERATOR_CANCELLED'
				""", Integer.class)).as("admin cancellations do not send the operator-cancelled SMS").isZero();
		assertThat(jdbc.queryForObject("""
				select count(*) from notifications
				where job_id = ? and template = 'SATELLITE_REQUEST_CLOSED' and status = 'SENT'
				  and body like 'TrailRescue: dispatch closed your rescue request%'
				""", Integer.class, acceptedJobId)).isEqualTo(1);
		assertThat(jdbc.queryForObject("""
				select count(*) from notifications where job_id = ? and template = 'SATELLITE_REQUEST_CLOSED'
				""", Integer.class, requestedJobId)).as("no SMS when an unaccepted request is closed").isZero();
		mockMvc.perform(post("/v1/admin/jobs/{jobId}/cancel", acceptedJobId)
						.with(operatorJwt(operatorUserId))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reason\":\"NOPE\"}"))
				.andExpect(status().isForbidden());
	}

	@Test
	void operatorCancelledSatelliteJobAppearsInEscalationQueueAndCanBeRecreatedAndResolved() throws Exception {
		UUID operatorUserId = insertReadyOperator(43.45, -80.49,
				"RECOVER_MOTORCYCLE", "RECOVER_ATV", "RECOVER_UTV", "RECOVER_FOUR_BY_FOUR", "HAS_WINCH");
		UUID jobId = acceptedSatelliteJob("SMRECOVER", "+15195550123", operatorUserId);
		UUID messageId = jdbc.queryForObject(
				"select id from satellite_messages where provider_message_id = 'SMRECOVER'", UUID.class);
		cancelAsOperator(jobId, operatorUserId);

		String list = mockMvc.perform(get("/v1/admin/escalations").with(adminJwt()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].jobId").value(jobId.toString()))
				.andExpect(jsonPath("$[0].publicReference").isNotEmpty())
				.andExpect(jsonPath("$[0].jobStatus").value("CANCELLED"))
				.andExpect(jsonPath("$[0].escalationType").value("OPERATOR_CANCELLED_SATELLITE"))
				.andExpect(jsonPath("$[0].status").value("OPEN"))
				.andExpect(jsonPath("$[0].createdAt").isNotEmpty())
				.andExpect(jsonPath("$[0].resolvedAt").value(Matchers.nullValue()))
				.andExpect(jsonPath("$[0].satelliteMessageId").value(messageId.toString()))
				.andReturn().getResponse().getContentAsString();
		String escalationId = list.replaceAll("(?s).*\"escalationId\":\"([^\"]+)\".*", "$1");

		// Recreate a REQUESTED job from the message whose job was cancelled; it awaits admin dispatch.
		String recreated = mockMvc.perform(post("/v1/admin/satellite-messages/{messageId}/create-job", messageId)
						.with(adminJwt())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"latitude":43.4516,"longitude":-80.4925,"vehicleType":"OTHER","situationType":"OTHER"}
								"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.parseStatus").value("MANUAL_JOB_CREATED"))
				.andReturn().getResponse().getContentAsString();
		UUID newJobId = UUID.fromString(recreated.replaceAll("(?s).*\"jobId\":\"([^\"]+)\".*", "$1"));
		assertThat(newJobId).isNotEqualTo(jobId);
		assertThat(jdbc.queryForObject("select status from jobs where id = ?", String.class, newJobId))
				.isEqualTo("REQUESTED");
		assertThat(jdbc.queryForObject("select count(*) from dispatch_attempts where job_id = ?",
				Integer.class, newJobId)).isZero();
		assertThat(jdbc.queryForObject("""
				select count(*) from audit_events
				where event_type = 'SATELLITE_JOB_RECREATED' and entity_id = ? and metadata->>'previousJobId' = ?
				  and metadata->>'jobId' = ?
				""", Integer.class, messageId, jobId.toString(), newJobId.toString())).isEqualTo(1);
		// The escalation keeps its message link after the message is relinked to the new job.
		mockMvc.perform(get("/v1/admin/escalations").with(adminJwt()))
				.andExpect(jsonPath("$[0].satelliteMessageId").value(messageId.toString()));
		// The new job is not cancelled, so a second recreate is rejected.
		mockMvc.perform(post("/v1/admin/satellite-messages/{messageId}/create-job", messageId)
						.with(adminJwt())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"latitude":43.4516,"longitude":-80.4925,"vehicleType":"OTHER","situationType":"OTHER"}
								"""))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("SATELLITE_MESSAGE_JOB_EXISTS"));

		mockMvc.perform(post("/v1/admin/escalations/{id}/resolve", escalationId)
						.with(adminJwt())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"note\":\"%s\"}".formatted("x".repeat(201))))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		String resolved = mockMvc.perform(post("/v1/admin/escalations/{id}/resolve", escalationId)
						.with(adminJwt())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"note\":\"Called sender, recreated job.\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.escalationId").value(escalationId))
				.andExpect(jsonPath("$.status").value("RESOLVED"))
				.andExpect(jsonPath("$.resolvedAt").isNotEmpty())
				.andReturn().getResponse().getContentAsString();
		mockMvc.perform(post("/v1/admin/escalations/{id}/resolve", escalationId).with(adminJwt()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("RESOLVED"))
				.andExpect(jsonPath("$.resolvedAt").value(
						resolved.replaceAll("(?s).*\"resolvedAt\":\"([^\"]+)\".*", "$1")));
		assertThat(jdbc.queryForObject("""
				select count(*) from audit_events
				where event_type = 'ADMIN_ESCALATION_RESOLVED' and entity_id = ?
				  and metadata->>'escalationType' = 'OPERATOR_CANCELLED_SATELLITE' and metadata->>'jobId' = ?
				  and metadata::text not like '%Called sender%'
				""", Integer.class, UUID.fromString(escalationId), jobId.toString())).isEqualTo(1);
		assertThat(jdbc.queryForObject("select resolution_note from dispatch_escalations where id = ?",
				String.class, UUID.fromString(escalationId))).isEqualTo("Called sender, recreated job.");
		mockMvc.perform(get("/v1/admin/escalations").with(adminJwt()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(0));
		mockMvc.perform(get("/v1/admin/escalations").param("status", "RESOLVED").param("limit", "999")
						.with(adminJwt()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].escalationId").value(escalationId));

		mockMvc.perform(get("/v1/admin/escalations").param("status", "BOGUS").with(adminJwt()))
				.andExpect(status().isBadRequest());
		mockMvc.perform(post("/v1/admin/escalations/{id}/resolve", UUID.randomUUID()).with(adminJwt()))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("ESCALATION_NOT_FOUND"));
		mockMvc.perform(get("/v1/admin/escalations").with(operatorJwt(operatorUserId)))
				.andExpect(status().isForbidden());
		mockMvc.perform(post("/v1/admin/escalations/{id}/resolve", escalationId).with(operatorJwt(operatorUserId)))
				.andExpect(status().isForbidden());
	}

	@Test
	void confirmDispatchWithDifferentOverridesAfterDispatchIsRejected() throws Exception {
		UUID jobId = receiveValidSatelliteJob("SMOVERRIDE409", "+15195550123");
		mockMvc.perform(post("/v1/admin/jobs/{jobId}/dispatch", jobId).with(adminJwt()))
				.andExpect(status().isOk());
		mockMvc.perform(post("/v1/admin/jobs/{jobId}/dispatch", jobId)
						.with(adminJwt())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"vehicleType\":\"MOTORCYCLE\"}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("JOB_INVALID_STATE"));
		mockMvc.perform(post("/v1/admin/jobs/{jobId}/dispatch", jobId)
						.with(adminJwt())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"vehicleType\":\"OTHER\",\"situationType\":\"OTHER\"}"))
				.andExpect(status().isOk());
		assertThat(jdbc.queryForObject("select vehicle_type from jobs where id = ?", String.class, jobId))
				.isEqualTo("OTHER");
	}

	@Test
	void satelliteSmsIsSentOnlyAfterCommitAndOnlyOnce() throws Exception {
		UUID jobId = receiveValidSatelliteJob("SMAFTERCOMMIT", "+15195550123");
		TransactionTemplate transaction = new TransactionTemplate(transactionManager);
		SmsTestConfiguration.SENT.clear();

		assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
			confirmationService.sendRequestClosedNotice(jobId, Instant.now());
			throw new IllegalStateException("forced failure after notice queued");
		})).isInstanceOf(IllegalStateException.class);
		assertThat(SmsTestConfiguration.SENT).isEmpty();
		assertThat(jdbc.queryForObject("select count(*) from notifications", Integer.class)).isZero();

		transaction.executeWithoutResult(status -> confirmationService.sendRequestClosedNotice(jobId, Instant.now()));
		transaction.executeWithoutResult(status -> confirmationService.sendRequestClosedNotice(jobId, Instant.now()));
		assertThat(SmsTestConfiguration.SENT).hasSize(1);
		assertThat(jdbc.queryForObject("""
				select status from notifications where job_id = ? and template = 'SATELLITE_REQUEST_CLOSED'
				""", String.class, jobId)).isEqualTo("SENT");
	}

	@Test
	void unexpectedSenderExceptionMarksNotificationFailedAndEscalatesWithoutFailingAccept() throws Exception {
		UUID operatorUserId = insertReadyOperator(43.45, -80.49,
				"RECOVER_MOTORCYCLE", "RECOVER_ATV", "RECOVER_UTV", "RECOVER_FOUR_BY_FOUR", "HAS_WINCH");
		UUID jobId = acceptedSatelliteJob("SMRUNTIME", "+15195550998", operatorUserId);

		assertThat(jdbc.queryForObject("select status from jobs where id = ?", String.class, jobId))
				.isEqualTo("ACCEPTED");
		assertThat(jdbc.queryForObject("""
				select status || ':' || error from notifications
				where job_id = ? and template = 'SATELLITE_OPERATOR_ACCEPTED'
				""", String.class, jobId)).isEqualTo("FAILED:SMS delivery failed (IllegalStateException).");
		assertThat(jdbc.queryForObject("""
				select count(*) from dispatch_escalations
				where job_id = ? and escalation_type = 'SATELLITE_CONFIRMATION_SMS_FAILED'
				""", Integer.class, jobId)).isEqualTo(1);
	}

	@Test
	void invalidCoordinateMessageReturnsNoContentAndCreatesAdminVisibleFailedParse() throws Exception {
		LinkedMultiValueMap<String, String> form = twilioForm("SMFAILED", "Battery low, stuck near north gate.");

		performWebhook(form, signature(form)).andExpect(status().isNoContent());

		UUID messageId = jdbc.queryForObject("select id from satellite_messages", UUID.class);
		assertThat(jdbc.queryForObject("select count(*) from jobs", Integer.class)).isZero();
		assertThat(jdbc.queryForObject("select parse_status from satellite_messages", String.class))
				.isEqualTo("FAILED");
		assertThat(jdbc.queryForObject("select count(*) from audit_events where event_type = 'SATELLITE_PARSE_FAILED'",
				Integer.class)).isEqualTo(1);

		mockMvc.perform(get("/v1/admin/satellite-messages")
						.param("status", "FAILED")
						.with(adminJwt()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].id").value(messageId.toString()))
				.andExpect(jsonPath("$[0].parseStatus").value("FAILED"));
	}

	@Test
	void adminCanCreateManualJobFromFailedSatelliteMessage() throws Exception {
		LinkedMultiValueMap<String, String> form = twilioForm("SMMANUAL", "Need help, coordinates unreadable.");
		performWebhook(form, signature(form)).andExpect(status().isNoContent());
		UUID messageId = jdbc.queryForObject("select id from satellite_messages", UUID.class);

		mockMvc.perform(post("/v1/admin/satellite-messages/{messageId}/create-job", messageId)
						.with(adminJwt())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "latitude":43.4516,
								  "longitude":-80.4925,
								  "vehicleType":"OTHER",
								  "situationType":"OTHER",
								  "notes":"Created manually from failed satellite message."
								}
								"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.parseStatus").value("MANUAL_JOB_CREATED"))
				.andExpect(jsonPath("$.jobId").isNotEmpty());

		assertThat(jdbc.queryForObject("select origin from jobs", String.class)).isEqualTo("ADMIN");
		assertThat(jdbc.queryForObject("select count(*) from dispatch_attempts", Integer.class))
				.as("admin-created jobs also wait for dispatch confirmation").isZero();
		assertThat(jdbc.queryForObject("select count(*) from audit_events where event_type = 'JOB_CREATED'",
				Integer.class)).isEqualTo(1);
		assertThat(jdbc.queryForObject("""
				select count(*) from audit_events
				where event_type = 'SATELLITE_MESSAGE_MANUAL_JOB_CREATED'
				""", Integer.class)).isEqualTo(1);
	}

	@Test
	void invalidTwilioSignatureIsRejectedBeforeStorage() throws Exception {
		performWebhook(twilioForm("SMBAD", "SOS 43.4516, -80.4925"), "bad-signature")
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("TWILIO_SIGNATURE_INVALID"));

		assertThat(jdbc.queryForObject("select count(*) from satellite_messages", Integer.class)).isZero();
	}

	@Test
	void acceptingSatelliteJobSendsOneShortConfirmationSms() throws Exception {
		LinkedMultiValueMap<String, String> form = twilioForm("SMACCEPT",
				"TrailRescue SOS https://maps.example.test/?lat=43.4516&lon=-80.4925");
		performWebhook(form, signature(form)).andExpect(status().isNoContent());
		UUID jobId = jdbc.queryForObject("select id from jobs", UUID.class);
		ManualOffer offer = createManualOffer(jobId);

		mockMvc.perform(post("/v1/operator/job-offers/{offerId}/accept", offer.offerId())
						.with(operatorJwt(offer.operatorUserId())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.job.status").value("ACCEPTED"));
		mockMvc.perform(post("/v1/operator/job-offers/{offerId}/accept", offer.offerId())
						.with(operatorJwt(offer.operatorUserId())))
				.andExpect(status().isOk());

		assertThat(jdbc.queryForObject("""
				select count(*) from notifications
				where job_id = ? and template = 'SATELLITE_OPERATOR_ACCEPTED' and status = 'SENT'
				""", Integer.class, jobId)).isEqualTo(1);
		String body = jdbc.queryForObject("select body from notifications where job_id = ?", String.class, jobId);
		assertThat(body).hasSizeLessThanOrEqualTo(160)
				.contains("TrailRescue:")
				.contains("accepted")
				.contains("911");
		assertThat(jdbc.queryForObject("""
				select count(*) from audit_events
				where event_type = 'SATELLITE_CONFIRMATION_SMS_SENT'
				""", Integer.class)).isEqualTo(1);
	}

	@Test
	void acceptingSatelliteJobEscalatesWhenConfirmationSmsFails() throws Exception {
		LinkedMultiValueMap<String, String> form = twilioForm("SMFAILSMS", "+15195550999",
				"TrailRescue SOS https://maps.example.test/?lat=43.4516&lon=-80.4925");
		performWebhook(form, signature(form)).andExpect(status().isNoContent());
		UUID jobId = jdbc.queryForObject("select id from jobs", UUID.class);
		ManualOffer offer = createManualOffer(jobId);

		mockMvc.perform(post("/v1/operator/job-offers/{offerId}/accept", offer.offerId())
						.with(operatorJwt(offer.operatorUserId())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.job.status").value("ACCEPTED"));

		assertThat(jdbc.queryForObject("""
				select count(*) from notifications
				where job_id = ? and template = 'SATELLITE_OPERATOR_ACCEPTED' and status = 'FAILED'
				""", Integer.class, jobId)).isEqualTo(1);
		assertThat(jdbc.queryForObject("""
				select count(*) from dispatch_escalations
				where job_id = ? and escalation_type = 'SATELLITE_CONFIRMATION_SMS_FAILED'
				""", Integer.class, jobId)).isEqualTo(1);
		assertThat(jdbc.queryForObject("""
				select count(*) from audit_events
				where event_type = 'SATELLITE_CONFIRMATION_SMS_FAILED'
				""", Integer.class)).isEqualTo(1);
	}

	private org.springframework.test.web.servlet.ResultActions performWebhook(LinkedMultiValueMap<String, String> form,
			String signature) throws Exception {
		return mockMvc.perform(post("/v1/webhooks/twilio/inbound-sms")
				.contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.header("X-Twilio-Signature", signature)
				.params(form));
	}

	private static LinkedMultiValueMap<String, String> twilioForm(String sid, String body) {
		return twilioForm(sid, "+15195550123", body);
	}

	private static LinkedMultiValueMap<String, String> twilioForm(String sid, String from, String body) {
		LinkedMultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("MessageSid", sid);
		form.add("From", from);
		form.add("To", "+15558675309");
		form.add("Body", body);
		return form;
	}

	private ManualOffer createManualOffer(UUID jobId) {
		UUID operatorUserId = UUID.randomUUID();
		UUID operatorId = UUID.randomUUID();
		UUID offerId = UUID.randomUUID();
		Instant now = Instant.now();
		jdbc.update("""
				insert into users (id, email, password_hash, phone, full_name, status, created_at, updated_at)
				values (?, ?, 'hash', '+15195550222', 'Alex Operator', 'ACTIVE', ?, ?)
				""", operatorUserId, "operator-" + operatorUserId + "@example.com",
				java.sql.Timestamp.from(now), java.sql.Timestamp.from(now));
		jdbc.update("insert into user_roles (user_id, role) values (?, 'OPERATOR')", operatorUserId);
		jdbc.update("""
				insert into operators (
				    id, user_id, business_name, contact_name, phone, region_code, verification_status,
				    availability_status, stripe_charges_enabled, stripe_payouts_enabled, created_at, updated_at
				) values (?, ?, 'Trail Recovery With A Very Long Name', 'Alex Operator', '+15195550222',
				    'CA-ON', 'APPROVED', 'ONLINE', true, true, ?, ?)
				""", operatorId, operatorUserId, java.sql.Timestamp.from(now), java.sql.Timestamp.from(now));
		jdbc.update("update jobs set status = 'OFFERED', updated_at = ? where id = ?",
				java.sql.Timestamp.from(now), jobId);
		jdbc.update("""
				insert into dispatch_offers
				    (id, job_id, operator_id, status, rank, distance_m, sent_at, expires_at)
				values (?, ?, ?, 'SENT', 1, 1200, ?, ?)
				""", offerId, jobId, operatorId, java.sql.Timestamp.from(now),
				java.sql.Timestamp.from(now.plusSeconds(120)));
		return new ManualOffer(operatorUserId, offerId);
	}

	private UUID receiveValidSatelliteJob(String sid, String sender) throws Exception {
		LinkedMultiValueMap<String, String> form = twilioForm(sid, sender,
				"TrailRescue SOS https://maps.example.test/?lat=43.4516&lon=-80.4925");
		performWebhook(form, signature(form)).andExpect(status().isNoContent());
		return jdbc.queryForObject("""
				select job_id from satellite_messages where provider_message_id = ?
				""", UUID.class, sid);
	}

	private UUID acceptedSatelliteJob(String sid, String sender, UUID operatorUserId) throws Exception {
		UUID jobId = receiveValidSatelliteJob(sid, sender);
		mockMvc.perform(post("/v1/admin/jobs/{jobId}/dispatch", jobId).with(adminJwt()))
				.andExpect(status().isOk());
		coordinator.processDueAttempts();
		mockMvc.perform(post("/v1/operator/job-offers/{offerId}/accept", sentOffer(jobId, operatorUserId))
						.with(operatorJwt(operatorUserId)))
				.andExpect(status().isOk());
		assertThat(availability(operatorUserId)).isEqualTo("BUSY");
		return jobId;
	}

	private void cancelAsOperator(UUID jobId, UUID operatorUserId) throws Exception {
		mockMvc.perform(post("/v1/jobs/{jobId}/cancel", jobId)
						.with(operatorJwt(operatorUserId))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reason\":\"VEHICLE_BREAKDOWN\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CANCELLED"));
	}

	private int offerCount(UUID jobId, UUID operatorUserId) {
		return jdbc.queryForObject("""
				select count(*) from dispatch_offers d join operators o on o.id = d.operator_id
				where d.job_id = ? and o.user_id = ?
				""", Integer.class, jobId, operatorUserId);
	}

	private UUID sentOffer(UUID jobId, UUID operatorUserId) {
		return jdbc.queryForObject("""
				select d.id from dispatch_offers d join operators o on o.id = d.operator_id
				where d.job_id = ? and o.user_id = ? and d.status = 'SENT'
				""", UUID.class, jobId, operatorUserId);
	}

	private String availability(UUID operatorUserId) {
		return jdbc.queryForObject("select availability_status from operators where user_id = ?", String.class,
				operatorUserId);
	}

	private UUID insertReadyOperator(double latitude, double longitude, String... capabilities) {
		UUID userId = UUID.randomUUID();
		UUID operatorId = UUID.randomUUID();
		java.sql.Timestamp now = java.sql.Timestamp.from(Instant.now());
		jdbc.update("""
				insert into users (id, email, password_hash, phone, full_name, status, created_at, updated_at)
				values (?, ?, 'hash', '+15195550222', 'Alex Operator', 'ACTIVE', ?, ?)
				""", userId, "operator-" + userId + "@example.com", now, now);
		jdbc.update("insert into user_roles (user_id, role) values (?, 'OPERATOR')", userId);
		jdbc.update("""
				insert into operators (
				    id, user_id, business_name, contact_name, phone, region_code, verification_status,
				    availability_status, stripe_charges_enabled, stripe_payouts_enabled, max_recovery_distance_km,
				    created_at, updated_at
				) values (?, ?, 'Trail Recovery', 'Alex Operator', '+15195550222', 'CA-ON', 'APPROVED', 'ONLINE',
				    true, true, 100, ?, ?)
				""", operatorId, userId, now, now);
		for (String capability : capabilities) {
			jdbc.update("insert into operator_capabilities (operator_id, capability) values (?, ?)",
					operatorId, capability);
		}
		jdbc.update("""
				insert into operator_service_zones (id, operator_id, name, zone, active, created_at, updated_at)
				values (?, ?, 'Waterloo Trails',
				    st_multi(st_geomfromtext('POLYGON((-81 43,-80 43,-80 44,-81 44,-81 43))', 4326)), true, ?, ?)
				""", UUID.randomUUID(), operatorId, now, now);
		jdbc.update("""
				insert into operator_locations (operator_id, location, accuracy_m, captured_at, updated_at)
				values (?, st_setsrid(st_makepoint(?, ?), 4326)::geography, 10, ?, ?)
				""", operatorId, longitude, latitude, now, now);
		return userId;
	}

	private static String signature(LinkedMultiValueMap<String, String> form) {
		return TwilioSignatureVerifier.sign("http://localhost/v1/webhooks/twilio/inbound-sms", form,
				"test-twilio-auth-token");
	}

	private static org.springframework.test.web.servlet.request.RequestPostProcessor adminJwt() {
		UUID adminUserId = UUID.randomUUID();
		return jwt().jwt(token -> token.subject(adminUserId.toString()).claim("roles", List.of("ADMIN")))
				.authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
	}

	private static org.springframework.test.web.servlet.request.RequestPostProcessor operatorJwt(UUID userId) {
		return jwt().jwt(token -> token.subject(userId.toString()).claim("roles", List.of("OPERATOR")))
				.authorities(new SimpleGrantedAuthority("ROLE_OPERATOR"));
	}

	private record ManualOffer(UUID operatorUserId, UUID offerId) {
	}

	@TestConfiguration
	static class SmsTestConfiguration {

		static final java.util.List<SatelliteSmsSender.SmsMessage> SENT =
				new java.util.concurrent.CopyOnWriteArrayList<>();

		@Bean
		@Primary
		SatelliteSmsSender satelliteSmsSender() {
			return message -> {
				if (message.to().equals("+15195550999")) {
					throw new SatelliteSmsDeliveryException("Simulated satellite SMS delivery failure.");
				}
				if (message.to().equals("+15195550998")) {
					throw new IllegalStateException("Simulated unexpected sender bug.");
				}
				SENT.add(message);
				return new SatelliteSmsSender.SmsSendResult("SMTEST-" + message.jobId());
			};
		}
	}
}
