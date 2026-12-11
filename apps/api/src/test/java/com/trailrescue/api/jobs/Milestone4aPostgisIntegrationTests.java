package com.trailrescue.api.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.trailrescue.api.dispatch.DispatchCoordinator;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
		"trailrescue.dispatch.scheduler-delay=60000",
		"trailrescue.dispatch.dispatch-deadline=PT5M",
		"trailrescue.dispatch.offer-ttl=PT2M",
		"trailrescue.dispatch.location-max-age=PT10M",
		"trailrescue.tracking.assumed-speed-kmh=30"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TRAILRESCUE_POSTGIS_TEST_URL", matches = ".+")
class Milestone4aPostgisIntegrationTests {

	private static final String RIDER_PHONE = "+15195550411";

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
	ObjectMapper objectMapper;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	DispatchCoordinator coordinator;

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
	void assignedOperatorProgressesJobToCompletionIdempotentlyAndIsReleased() throws Exception {
		Session operator = registerOperator();
		configureOperator(operator);
		Session rider = registerRider(RIDER_PHONE);
		UUID vehicleId = createVehicle(rider.token(), "MOTORCYCLE");
		UUID jobId = acceptedJob(rider, vehicleId, operator);

		// Tracking is visible to the assigned rider while ACCEPTED.
		mockMvc.perform(get("/v1/rider/jobs/active").header("Authorization", bearer(rider.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("ACCEPTED"))
				.andExpect(jsonPath("$.tracking.operatorDisplayName").value("Trail Recovery"))
				.andExpect(jsonPath("$.tracking.operatorPhone").value("+15195550222"));

		String enRoute = mockMvc.perform(post("/v1/operator/jobs/{jobId}/en-route", jobId)
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("EN_ROUTE"))
				.andExpect(jsonPath("$.enRouteAt").isNotEmpty())
				.andExpect(jsonPath("$.tracking").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.riderContact.phone").value(RIDER_PHONE))
				.andReturn().getResponse().getContentAsString();
		String enRouteRetry = mockMvc.perform(post("/v1/operator/jobs/{jobId}/en-route", jobId)
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("EN_ROUTE"))
				.andReturn().getResponse().getContentAsString();
		assertThat(json(enRouteRetry).get("enRouteAt").asText()).isEqualTo(json(enRoute).get("enRouteAt").asText());

		mockMvc.perform(get("/v1/rider/jobs/active").header("Authorization", bearer(rider.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("EN_ROUTE"))
				.andExpect(jsonPath("$.tracking.operatorDisplayName").value("Trail Recovery"))
				.andExpect(jsonPath("$.tracking.operatorPhone").value("+15195550222"))
				.andExpect(jsonPath("$.tracking.latestLocation.latitude").value(43.45))
				.andExpect(jsonPath("$.tracking.latestLocation.longitude").value(-80.49))
				.andExpect(jsonPath("$.tracking.latestLocation.accuracyMeters").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.tracking.latestLocation.capturedAt").isNotEmpty())
				.andExpect(jsonPath("$.tracking.stale").value(false))
				.andExpect(jsonPath("$.tracking.etaMinutes").value(5))
				.andExpect(jsonPath("$.tracking.etaApproximate").value(true));
		mockMvc.perform(get("/v1/jobs/{jobId}", jobId).header("Authorization", bearer(rider.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.tracking.etaMinutes").value(5));
		mockMvc.perform(get("/v1/operator/jobs/active").header("Authorization", bearer(operator.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("EN_ROUTE"))
				.andExpect(jsonPath("$.tracking").value(Matchers.nullValue()));
		mockMvc.perform(get("/v1/jobs/{jobId}", jobId).header("Authorization", bearer(operator.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.tracking").value(Matchers.nullValue()));

		mockMvc.perform(post("/v1/operator/jobs/{jobId}/arrived", jobId)
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("ARRIVED"))
				.andExpect(jsonPath("$.arrivedAt").isNotEmpty());
		mockMvc.perform(post("/v1/operator/jobs/{jobId}/arrived", jobId)
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("ARRIVED"));
		mockMvc.perform(get("/v1/rider/jobs/active").header("Authorization", bearer(rider.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("ARRIVED"))
				.andExpect(jsonPath("$.tracking.operatorDisplayName").value("Trail Recovery"));
		assertThat(availability(operator)).isEqualTo("BUSY");

		mockMvc.perform(post("/v1/operator/jobs/{jobId}/complete", jobId)
						.header("Authorization", bearer(operator.token()))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"notes\":\"  Towed to trailhead parking.  \"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COMPLETED"))
				.andExpect(jsonPath("$.completedAt").isNotEmpty())
				.andExpect(jsonPath("$.completionNotes").value("Towed to trailhead parking."));
		mockMvc.perform(post("/v1/operator/jobs/{jobId}/complete", jobId)
						.header("Authorization", bearer(operator.token()))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"notes\":\"different retry notes\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COMPLETED"))
				.andExpect(jsonPath("$.completionNotes").value("Towed to trailhead parking."));
		mockMvc.perform(post("/v1/operator/jobs/{jobId}/complete", jobId)
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COMPLETED"));

		assertThat(jdbc.queryForObject("""
				select count(*) from jobs
				where id = ? and en_route_at is not null and arrived_at is not null and completed_at is not null
				  and accepted_at <= en_route_at and en_route_at <= arrived_at and arrived_at <= completed_at
				""", Integer.class, jobId)).isEqualTo(1);
		for (String toStatus : List.of("EN_ROUTE", "ARRIVED", "COMPLETED")) {
			assertThat(jdbc.queryForObject("""
					select count(*) from job_status_history
					where job_id = ? and to_status = ? and actor_type = 'OPERATOR' and actor_id = ?
					""", Integer.class, jobId, toStatus, operator.userId())).as(toStatus).isEqualTo(1);
			assertThat(jdbc.queryForObject("""
					select count(*) from audit_events
					where entity_type = 'JOB' and entity_id = ? and event_type = 'JOB_STATUS_CHANGED'
					  and metadata->>'toStatus' = ?
					""", Integer.class, jobId, toStatus)).as(toStatus).isEqualTo(1);
		}
		assertThat(jdbc.queryForObject("""
				select count(*) from audit_events where event_type = 'OPERATOR_RELEASED' and metadata->>'jobId' = ?
				""", Integer.class, jobId.toString())).isEqualTo(1);
		assertThat(availability(operator)).isEqualTo("ONLINE");

		// Completed jobs are no longer active and no longer tracked.
		mockMvc.perform(get("/v1/rider/jobs/active").header("Authorization", bearer(rider.token())))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("ACTIVE_JOB_NOT_FOUND"));
		mockMvc.perform(get("/v1/operator/jobs/active").header("Authorization", bearer(operator.token())))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("ACTIVE_JOB_NOT_FOUND"));
		mockMvc.perform(get("/v1/jobs/{jobId}", jobId).header("Authorization", bearer(rider.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COMPLETED"))
				.andExpect(jsonPath("$.tracking").value(Matchers.nullValue()));
		mockMvc.perform(get("/v1/jobs/{jobId}", jobId).header("Authorization", bearer(operator.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COMPLETED"))
				.andExpect(jsonPath("$.riderContact").value(Matchers.nullValue()));

		// Backward transitions after completion are rejected.
		mockMvc.perform(post("/v1/operator/jobs/{jobId}/en-route", jobId)
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("JOB_INVALID_STATE"));

		// Rider can request again (active index released) and the released operator gets the new offer.
		String created = mockMvc.perform(post("/v1/rescue-requests")
						.header("Authorization", bearer(rider.token()))
						.header("Idempotency-Key", UUID.randomUUID())
						.contentType(MediaType.APPLICATION_JSON)
						.content(rescueBody(vehicleId)))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		UUID secondJobId = UUID.fromString(json(created).get("jobId").asText());
		coordinator.processDueAttempts();
		JsonNode offer = currentOffer(operator);
		assertThat(offer).isNotNull();
		assertThat(offer.get("job").get("jobId").asText()).isEqualTo(secondJobId.toString());
	}

	@Test
	void skippedBackwardUnknownAndUnauthorizedProgressIsRejected() throws Exception {
		Session operator = registerOperator();
		configureOperator(operator);
		Session otherOperator = registerOperator();
		Session rider = registerRider(RIDER_PHONE);
		Session unrelatedRider = registerRider("+15195550499");
		UUID jobId = acceptedJob(rider, createVehicle(rider.token(), "MOTORCYCLE"), operator);

		mockMvc.perform(post("/v1/operator/jobs/{jobId}/complete", jobId)
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("JOB_INVALID_STATE"));

		mockMvc.perform(post("/v1/operator/jobs/{jobId}/en-route", jobId)
						.header("Authorization", bearer(otherOperator.token())))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
		mockMvc.perform(post("/v1/operator/jobs/{jobId}/en-route", UUID.randomUUID())
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
		mockMvc.perform(post("/v1/operator/jobs/{jobId}/en-route", jobId)
						.header("Authorization", bearer(rider.token())))
				.andExpect(status().isForbidden());

		// ACCEPTED -> ARRIVED is allowed (operator skipped en route), ARRIVED -> EN_ROUTE is not.
		mockMvc.perform(post("/v1/operator/jobs/{jobId}/arrived", jobId)
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("ARRIVED"));
		mockMvc.perform(post("/v1/operator/jobs/{jobId}/en-route", jobId)
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("JOB_INVALID_STATE"));

		mockMvc.perform(post("/v1/operator/jobs/{jobId}/complete", jobId)
						.header("Authorization", bearer(operator.token()))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"notes\":\"%s\"}".formatted("x".repeat(501))))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		mockMvc.perform(post("/v1/operator/jobs/{jobId}/complete", jobId)
						.header("Authorization", bearer(otherOperator.token())))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
		assertThat(jdbc.queryForObject("select status from jobs where id = ?", String.class, jobId))
				.isEqualTo("ARRIVED");

		// Unrelated rider and operator cannot read the job or its tracking.
		mockMvc.perform(get("/v1/jobs/{jobId}", jobId).header("Authorization", bearer(unrelatedRider.token())))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
		mockMvc.perform(get("/v1/rider/jobs/active").header("Authorization", bearer(unrelatedRider.token())))
				.andExpect(status().isNotFound());
		mockMvc.perform(get("/v1/jobs/{jobId}", jobId).header("Authorization", bearer(otherOperator.token())))
				.andExpect(status().isNotFound());
		mockMvc.perform(post("/v1/jobs/{jobId}/cancel", jobId)
						.header("Authorization", bearer(unrelatedRider.token()))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reason\":\"NOT_MINE\"}"))
				.andExpect(status().isNotFound());
	}

	@Test
	void riderCancelFromEnRouteReleasesOperatorAndRetryDoesNotReleaseAgain() throws Exception {
		Session operator = registerOperator();
		configureOperator(operator);
		Session rider = registerRider(RIDER_PHONE);
		UUID jobId = acceptedJob(rider, createVehicle(rider.token(), "MOTORCYCLE"), operator);
		mockMvc.perform(post("/v1/operator/jobs/{jobId}/en-route", jobId)
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isOk());

		cancelAsRider(rider, jobId);
		assertThat(availability(operator)).isEqualTo("ONLINE");
		assertCancelledAudited(jobId, "EN_ROUTE", "RIDER");

		// Simulate the operator taking another job, then a retried cancel on the old job.
		jdbc.update("update operators set availability_status = 'BUSY' where user_id = ?", operator.userId());
		cancelAsRider(rider, jobId);
		assertThat(availability(operator)).isEqualTo("BUSY");
		assertThat(jdbc.queryForObject("""
				select count(*) from job_status_history where job_id = ? and to_status = 'CANCELLED'
				""", Integer.class, jobId)).isEqualTo(1);

		mockMvc.perform(post("/v1/operator/jobs/{jobId}/arrived", jobId)
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("JOB_INVALID_STATE"));
	}

	@Test
	void riderCancelFromArrivedReleasesOperator() throws Exception {
		Session operator = registerOperator();
		configureOperator(operator);
		Session rider = registerRider(RIDER_PHONE);
		UUID jobId = acceptedJob(rider, createVehicle(rider.token(), "MOTORCYCLE"), operator);
		mockMvc.perform(post("/v1/operator/jobs/{jobId}/arrived", jobId)
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isOk());

		cancelAsRider(rider, jobId);
		assertThat(availability(operator)).isEqualTo("ONLINE");
		assertCancelledAudited(jobId, "ARRIVED", "RIDER");
		mockMvc.perform(get("/v1/operator/jobs/active").header("Authorization", bearer(operator.token())))
				.andExpect(status().isNotFound());
		mockMvc.perform(get("/v1/jobs/{jobId}", jobId).header("Authorization", bearer(rider.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.tracking").value(Matchers.nullValue()));
	}

	@Test
	void assignedOperatorCanCancelFromEnRoute() throws Exception {
		Session operator = registerOperator();
		configureOperator(operator);
		Session rider = registerRider(RIDER_PHONE);
		UUID jobId = acceptedJob(rider, createVehicle(rider.token(), "MOTORCYCLE"), operator);
		mockMvc.perform(post("/v1/operator/jobs/{jobId}/en-route", jobId)
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isOk());

		mockMvc.perform(post("/v1/jobs/{jobId}/cancel", jobId)
						.header("Authorization", bearer(operator.token()))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reason\":\"VEHICLE_BREAKDOWN\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CANCELLED"));
		assertThat(availability(operator)).isEqualTo("ONLINE");
		assertCancelledAudited(jobId, "EN_ROUTE", "OPERATOR");
	}

	@Test
	void staleOperatorLocationIsFlaggedAndHasNoEta() throws Exception {
		Session operator = registerOperator();
		configureOperator(operator);
		Session rider = registerRider(RIDER_PHONE);
		UUID jobId = acceptedJob(rider, createVehicle(rider.token(), "MOTORCYCLE"), operator);
		jdbc.update("""
				update operator_locations set captured_at = now() - interval '30 minutes'
				where operator_id = (select operator_id from jobs where id = ?)
				""", jobId);

		mockMvc.perform(get("/v1/rider/jobs/active").header("Authorization", bearer(rider.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.tracking.latestLocation").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.tracking.stale").value(true))
				.andExpect(jsonPath("$.tracking.etaMinutes").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.tracking.etaApproximate").value(true));

		// Missing location: tracking still shows contact, no location, stale, no ETA. Transitions still work.
		jdbc.update("delete from operator_locations");
		mockMvc.perform(get("/v1/rider/jobs/active").header("Authorization", bearer(rider.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.tracking.operatorDisplayName").value("Trail Recovery"))
				.andExpect(jsonPath("$.tracking.latestLocation").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.tracking.stale").value(true))
				.andExpect(jsonPath("$.tracking.etaMinutes").value(Matchers.nullValue()));
		mockMvc.perform(post("/v1/operator/jobs/{jobId}/en-route", jobId)
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isOk());
	}

	@Test
	void adminCanListAndInspectJobTimelineButOthersCannot() throws Exception {
		Session operator = registerOperator();
		configureOperator(operator);
		Session rider = registerRider(RIDER_PHONE);
		UUID jobId = acceptedJob(rider, createVehicle(rider.token(), "MOTORCYCLE"), operator);
		for (String step : List.of("en-route", "arrived", "complete")) {
			mockMvc.perform(post("/v1/operator/jobs/{jobId}/" + step, jobId)
							.header("Authorization", bearer(operator.token())))
					.andExpect(status().isOk());
		}

		mockMvc.perform(get("/v1/admin/jobs").with(adminJwt()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].jobId").value(jobId.toString()))
				.andExpect(jsonPath("$[0].status").value("COMPLETED"))
				.andExpect(jsonPath("$[0].operator.displayName").value("Trail Recovery"));
		mockMvc.perform(get("/v1/admin/jobs").param("status", "COMPLETED").param("limit", "500").with(adminJwt()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1));
		mockMvc.perform(get("/v1/admin/jobs").param("status", "ARRIVED").with(adminJwt()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(0));
		mockMvc.perform(get("/v1/admin/jobs").param("status", "NOT_A_STATUS").with(adminJwt()))
				.andExpect(status().isBadRequest());

		String detail = mockMvc.perform(get("/v1/admin/jobs/{jobId}", jobId).with(adminJwt()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COMPLETED"))
				.andExpect(jsonPath("$.completedAt").isNotEmpty())
				.andExpect(jsonPath("$.enRouteAt").isNotEmpty())
				.andExpect(jsonPath("$.arrivedAt").isNotEmpty())
				.andExpect(jsonPath("$.operator.operatorId").isNotEmpty())
				.andExpect(jsonPath("$.operator.displayName").value("Trail Recovery"))
				.andExpect(jsonPath("$.operatorLocation.capturedAt").isNotEmpty())
				.andExpect(jsonPath("$.operatorLocation.stale").value(false))
				.andReturn().getResponse().getContentAsString();
		List<String> toStatuses = new ArrayList<>();
		for (JsonNode entry : json(detail).get("timeline")) {
			toStatuses.add(entry.get("toStatus").asText());
			assertThat(entry.get("actorType").asText()).isNotBlank();
			assertThat(entry.get("createdAt").asText()).isNotBlank();
		}
		assertThat(toStatuses).containsSubsequence("REQUESTED", "ACCEPTED", "EN_ROUTE", "ARRIVED", "COMPLETED")
				.contains("DISPATCHING", "OFFERED");
		JsonNode completedEntry = json(detail).get("timeline").get(toStatuses.indexOf("COMPLETED"));
		assertThat(completedEntry.get("fromStatus").asText()).isEqualTo("ARRIVED");
		assertThat(completedEntry.get("actorType").asText()).isEqualTo("OPERATOR");
		assertThat(completedEntry.get("reasonCode").asText()).isEqualTo("OPERATOR_COMPLETED");

		assertThat(jdbc.queryForObject("""
				select count(*) from audit_events
				where event_type = 'ADMIN_JOB_VIEWED' and entity_id = ? and actor_type = 'ADMIN'
				""", Integer.class, jobId)).isEqualTo(1);
		assertThat(json(detail).get("awaitingDispatchConfirmation").asBoolean()).isFalse();
		mockMvc.perform(get("/v1/admin/jobs").with(adminJwt()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].awaitingDispatchConfirmation").value(false));
		assertThat(jdbc.queryForObject("select count(*) from audit_events where event_type = 'ADMIN_JOB_VIEWED'",
				Integer.class)).as("list does not audit").isEqualTo(1);

		mockMvc.perform(get("/v1/admin/jobs/{jobId}", UUID.randomUUID()).with(adminJwt()))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
		mockMvc.perform(get("/v1/admin/jobs").header("Authorization", bearer(rider.token())))
				.andExpect(status().isForbidden());
		mockMvc.perform(get("/v1/admin/jobs/{jobId}", jobId).header("Authorization", bearer(operator.token())))
				.andExpect(status().isForbidden());
	}

	@Test
	void riderLocationIsRoundedAndOnlyPostAcceptanceLocationIsShared() throws Exception {
		Session operator = registerOperator();
		configureOperator(operator);
		Session rider = registerRider(RIDER_PHONE);
		UUID jobId = acceptedJob(rider, createVehicle(rider.token(), "MOTORCYCLE"), operator);

		putLocation(operator, 43.456789, -80.491234, Instant.now());
		mockMvc.perform(get("/v1/rider/jobs/active").header("Authorization", bearer(rider.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.tracking.latestLocation.latitude").value(43.457))
				.andExpect(jsonPath("$.tracking.latestLocation.longitude").value(-80.491))
				.andExpect(jsonPath("$.tracking.latestLocation.accuracyMeters").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.tracking.stale").value(false))
				.andExpect(jsonPath("$.tracking.etaMinutes").value(5));
		mockMvc.perform(put("/v1/operator/location")
						.header("Authorization", bearer(operator.token()))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"latitude\":43.9,\"longitude\":-80.9,\"accuracyMeters\":10,\"capturedAt\":\"%s\"}"
								.formatted(Instant.now().minusSeconds(120))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.applied").value(false));

		// A fresh location captured before acceptance (e.g. a home base) is never shared.
		jdbc.update("""
				update operator_locations
				set captured_at = (select accepted_at - interval '1 second' from jobs where id = ?),
				    updated_at = (select accepted_at - interval '1 second' from jobs where id = ?)
				where operator_id = (select operator_id from jobs where id = ?)
				""", jobId, jobId, jobId);
		mockMvc.perform(get("/v1/rider/jobs/active").header("Authorization", bearer(rider.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.tracking.operatorDisplayName").value("Trail Recovery"))
				.andExpect(jsonPath("$.tracking.latestLocation").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.tracking.stale").value(true))
				.andExpect(jsonPath("$.tracking.etaMinutes").value(Matchers.nullValue()));
	}

	@Test
	void unapprovedAssignedOperatorCannotProgressJob() throws Exception {
		Session operator = registerOperator();
		configureOperator(operator);
		Session rider = registerRider(RIDER_PHONE);
		UUID jobId = acceptedJob(rider, createVehicle(rider.token(), "MOTORCYCLE"), operator);
		jdbc.update("update operators set verification_status = 'SUSPENDED' where user_id = ?", operator.userId());

		mockMvc.perform(post("/v1/operator/jobs/{jobId}/en-route", jobId)
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("OPERATOR_NOT_APPROVED"));
		assertThat(jdbc.queryForObject("select status from jobs where id = ?", String.class, jobId))
				.isEqualTo("ACCEPTED");
	}

	@Test
	void futureSkewedLocationSentBeforeAcceptanceIsNotShared() throws Exception {
		Session operator = registerOperator();
		configureOperator(operator);
		Session rider = registerRider(RIDER_PHONE);
		String created = mockMvc.perform(post("/v1/rescue-requests")
						.header("Authorization", bearer(rider.token()))
						.header("Idempotency-Key", UUID.randomUUID())
						.contentType(MediaType.APPLICATION_JSON)
						.content(rescueBody(createVehicle(rider.token(), "MOTORCYCLE"))))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		UUID jobId = UUID.fromString(json(created).get("jobId").asText());
		// Client clock 50s ahead: capturedAt would look post-acceptance, but the server received it before.
		putLocation(operator, 43.45, -80.49, Instant.now().plusSeconds(50));
		coordinator.processDueAttempts();
		JsonNode offer = currentOffer(operator);
		mockMvc.perform(post("/v1/operator/job-offers/{offerId}/accept", offer.get("offerId").asText())
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isOk());

		mockMvc.perform(get("/v1/jobs/{jobId}", jobId).header("Authorization", bearer(rider.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("ACCEPTED"))
				.andExpect(jsonPath("$.tracking.latestLocation").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.tracking.stale").value(true));
	}

	@Test
	void equalCapturedAtIsIgnoredAndAdminViewAuditIsDeduplicated() throws Exception {
		Session operator = registerOperator();
		configureOperator(operator);
		Session rider = registerRider(RIDER_PHONE);
		UUID jobId = acceptedJob(rider, createVehicle(rider.token(), "MOTORCYCLE"), operator);
		Instant capturedAt = Instant.now();
		putLocation(operator, 43.451, -80.491, capturedAt);
		mockMvc.perform(put("/v1/operator/location")
						.header("Authorization", bearer(operator.token()))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"latitude\":43.9,\"longitude\":-80.9,\"accuracyMeters\":10,\"capturedAt\":\"%s\"}"
								.formatted(capturedAt)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.applied").value(false));
		mockMvc.perform(get("/v1/rider/jobs/active").header("Authorization", bearer(rider.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.tracking.latestLocation.latitude").value(43.451));

		UUID adminId = UUID.randomUUID();
		for (int i = 0; i < 3; i++) {
			mockMvc.perform(get("/v1/admin/jobs/{jobId}", jobId).with(adminJwt(adminId)))
					.andExpect(status().isOk());
		}
		mockMvc.perform(get("/v1/admin/jobs/{jobId}", jobId).with(adminJwt(UUID.randomUUID())))
				.andExpect(status().isOk());
		assertThat(jdbc.queryForObject("""
				select count(*) from audit_events where event_type = 'ADMIN_JOB_VIEWED' and entity_id = ?
				""", Integer.class, jobId)).isEqualTo(2);
		assertThat(jdbc.queryForObject("""
				select count(*) from audit_events where event_type = 'ADMIN_JOB_VIEWED' and actor_id = ?
				""", Integer.class, adminId)).isEqualTo(1);
		// Outside the 10 minute window a new view is audited again.
		jdbc.update("""
				update audit_events set created_at = created_at - interval '11 minutes'
				where event_type = 'ADMIN_JOB_VIEWED' and actor_id = ?
				""", adminId);
		mockMvc.perform(get("/v1/admin/jobs/{jobId}", jobId).with(adminJwt(adminId))).andExpect(status().isOk());
		assertThat(jdbc.queryForObject("""
				select count(*) from audit_events where event_type = 'ADMIN_JOB_VIEWED' and actor_id = ?
				""", Integer.class, adminId)).isEqualTo(2);
	}

	private UUID acceptedJob(Session rider, UUID vehicleId, Session operator) throws Exception {
		String created = mockMvc.perform(post("/v1/rescue-requests")
						.header("Authorization", bearer(rider.token()))
						.header("Idempotency-Key", UUID.randomUUID())
						.contentType(MediaType.APPLICATION_JSON)
						.content(rescueBody(vehicleId)))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		UUID jobId = UUID.fromString(json(created).get("jobId").asText());
		coordinator.processDueAttempts();
		JsonNode offer = currentOffer(operator);
		assertThat(offer).isNotNull();
		mockMvc.perform(post("/v1/operator/job-offers/{offerId}/accept", offer.get("offerId").asText())
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.job.status").value("ACCEPTED"));
		assertThat(availability(operator)).isEqualTo("BUSY");
		// Rider tracking only shares locations captured after acceptance.
		putLocation(operator, 43.45, -80.49, Instant.now());
		return jobId;
	}

	private void cancelAsRider(Session rider, UUID jobId) throws Exception {
		mockMvc.perform(post("/v1/jobs/{jobId}/cancel", jobId)
						.header("Authorization", bearer(rider.token()))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reason\":\"RIDER_SELF_RECOVERED\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CANCELLED"))
				.andExpect(jsonPath("$.tracking").value(Matchers.nullValue()));
	}

	private void assertCancelledAudited(UUID jobId, String fromStatus, String actorType) {
		assertThat(jdbc.queryForObject("""
				select count(*) from job_status_history
				where job_id = ? and from_status = ? and to_status = 'CANCELLED' and actor_type = ?
				""", Integer.class, jobId, fromStatus, actorType)).isEqualTo(1);
		assertThat(jdbc.queryForObject("""
				select count(*) from audit_events
				where entity_id = ? and event_type = 'JOB_STATUS_CHANGED'
				  and metadata->>'fromStatus' = ? and metadata->>'toStatus' = 'CANCELLED'
				""", Integer.class, jobId, fromStatus)).isEqualTo(1);
		assertThat(jdbc.queryForObject("""
				select count(*) from audit_events where event_type = 'OPERATOR_RELEASED' and metadata->>'jobId' = ?
				""", Integer.class, jobId.toString())).isEqualTo(1);
	}

	private String availability(Session operator) {
		return jdbc.queryForObject("select availability_status from operators where user_id = ?", String.class,
				operator.userId());
	}

	private void configureOperator(Session operator) throws Exception {
		mockMvc.perform(put("/v1/operator/capabilities")
						.header("Authorization", bearer(operator.token()))
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "capabilities":["RECOVER_MOTORCYCLE","HAS_WINCH"],
								  "maxRecoveryDistanceKmFromTrailhead":100,
								  "baseRateCentsPerHour":15000,
								  "currency":"CAD"
								}
								"""))
				.andExpect(status().isOk());
		mockMvc.perform(post("/v1/operator/service-zones")
						.header("Authorization", bearer(operator.token()))
						.contentType(MediaType.APPLICATION_JSON)
						.content(zoneBody()))
				.andExpect(status().isCreated());
		mockMvc.perform(put("/v1/operator/location")
						.header("Authorization", bearer(operator.token()))
						.contentType(MediaType.APPLICATION_JSON)
						.content(locationBody()))
				.andExpect(status().isOk());
		jdbc.update("""
				update operators set verification_status = 'APPROVED',
				    stripe_charges_enabled = true, stripe_payouts_enabled = true
				where user_id = ?
				""", operator.userId());
		mockMvc.perform(put("/v1/operator/availability")
						.header("Authorization", bearer(operator.token()))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"status\":\"ONLINE\"}"))
				.andExpect(status().isOk());
	}

	private Session registerRider(String phone) throws Exception {
		return register("""
				{
				  "role":"RIDER",
				  "email":"rider-%s@example.com",
				  "password":"correct horse battery staple",
				  "fullName":"Jamie Rider",
				  "phone":"%s"
				}
				""".formatted(UUID.randomUUID(), phone));
	}

	private Session registerOperator() throws Exception {
		return register("""
				{
				  "role":"OPERATOR",
				  "email":"operator-%s@example.com",
				  "password":"correct horse battery staple",
				  "fullName":"Alex Operator",
				  "phone":"+15195550222",
				  "businessName":"Trail Recovery",
				  "regionCode":"CA-ON"
				}
				""".formatted(UUID.randomUUID()));
	}

	private Session register(String body) throws Exception {
		String response = mockMvc.perform(post("/v1/auth/register")
						.contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		JsonNode json = json(response);
		return new Session(json.get("accessToken").asText(),
				UUID.fromString(json.get("user").get("id").asText()));
	}

	private UUID createVehicle(String token, String type) throws Exception {
		String response = mockMvc.perform(post("/v1/rider/vehicles")
						.header("Authorization", bearer(token))
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"type":"%s","make":"Honda","model":"Trail"}
								""".formatted(type)))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		return UUID.fromString(json(response).get("id").asText());
	}

	private static String rescueBody(UUID vehicleId) {
		return """
				{
				  "vehicleId":"%s",
				  "vehicleType":"MOTORCYCLE",
				  "situationType":"MECHANICAL_BREAKDOWN",
				  "notes":"Bike will not start.",
				  "location":{"latitude":43.4516,"longitude":-80.4925,"accuracyMeters":12}
				}
				""".formatted(vehicleId);
	}

	private static String zoneBody() {
		return """
				{
				  "name":"Waterloo Trails",
				  "geoJson":{
				    "type":"Polygon",
				    "coordinates":[[[-81.0,43.0],[-80.0,43.0],[-80.0,44.0],[-81.0,44.0],[-81.0,43.0]]]
				  }
				}
				""";
	}

	private void putLocation(Session operator, double latitude, double longitude, Instant capturedAt)
			throws Exception {
		mockMvc.perform(put("/v1/operator/location")
						.header("Authorization", bearer(operator.token()))
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"latitude":%s,"longitude":%s,"accuracyMeters":10,"capturedAt":"%s"}
								""".formatted(latitude, longitude, capturedAt)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.applied").value(true));
	}

	private static String locationBody() {
		return """
				{
				  "latitude":43.45,
				  "longitude":-80.49,
				  "accuracyMeters":10,
				  "capturedAt":"%s"
				}
				""".formatted(Instant.now());
	}

	private JsonNode currentOffer(Session operator) throws Exception {
		var response = mockMvc.perform(get("/v1/operator/job-offers/current")
						.header("Authorization", bearer(operator.token())))
				.andReturn().getResponse();
		assertThat(response.getStatus()).isIn(200, 204);
		String body = response.getContentAsString();
		return body == null || body.isBlank() ? null : json(body);
	}

	private JsonNode json(String value) {
		return objectMapper.readTree(value);
	}

	private static RequestPostProcessor adminJwt() {
		return adminJwt(UUID.randomUUID());
	}

	private static RequestPostProcessor adminJwt(UUID adminUserId) {
		return jwt().jwt(token -> token.subject(adminUserId.toString()).claim("roles", List.of("ADMIN")))
				.authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
	}

	private static String bearer(String token) {
		return "Bearer " + token;
	}

	private record Session(String token, UUID userId) {
	}
}
