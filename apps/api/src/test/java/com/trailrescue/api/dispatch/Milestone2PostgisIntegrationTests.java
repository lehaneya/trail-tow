package com.trailrescue.api.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
		"trailrescue.dispatch.scheduler-delay=60000",
		"trailrescue.dispatch.dispatch-deadline=PT5M",
		"trailrescue.dispatch.offer-ttl=PT2M"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TRAILRESCUE_POSTGIS_TEST_URL", matches = ".+")
class Milestone2PostgisIntegrationTests {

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

	@Autowired
	DispatchOfferService offerService;

	@BeforeEach
	void cleanDatabase() {
		jdbc.execute("""
				truncate table audit_events, password_reset_tokens, refresh_tokens, dispatch_escalations,
				    dispatch_attempts, dispatch_offers, notifications, job_status_history, jobs, operator_locations,
				    operator_service_zones, operator_capabilities, operators, rider_vehicles, riders,
				    user_roles, users restart identity cascade
				""");
	}

	@Test
	void riderCreationIsIdempotentAndEnforcesOwnershipValidationAndOneActiveJob() throws Exception {
		Session rider = registerRider("+15195550111");
		Session otherRider = registerRider("+15195550112");
		UUID vehicleId = createVehicle(rider.token(), "MOTORCYCLE");
		UUID otherVehicleId = createVehicle(otherRider.token(), "ATV");
		UUID key = UUID.randomUUID();
		String body = rescueBody(vehicleId, "MOTORCYCLE", 43.4516, -80.4925);

		String first = mockMvc.perform(post("/v1/rescue-requests")
						.header("Authorization", bearer(rider.token()))
						.header("Idempotency-Key", key)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("REQUESTED"))
				.andReturn().getResponse().getContentAsString();

		String replay = mockMvc.perform(post("/v1/rescue-requests")
						.header("Authorization", bearer(rider.token()))
						.header("Idempotency-Key", key)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		assertThat(objectMapper.readTree(replay).get("jobId").asText())
				.isEqualTo(objectMapper.readTree(first).get("jobId").asText());

		mockMvc.perform(post("/v1/rescue-requests")
						.header("Authorization", bearer(rider.token()))
						.header("Idempotency-Key", key)
						.contentType(MediaType.APPLICATION_JSON)
						.content(rescueBody(vehicleId, "MOTORCYCLE", 43.5, -80.5)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

		mockMvc.perform(post("/v1/rescue-requests")
						.header("Authorization", bearer(rider.token()))
						.header("Idempotency-Key", UUID.randomUUID())
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RIDER_ACTIVE_JOB_EXISTS"));

		mockMvc.perform(post("/v1/rescue-requests")
						.header("Authorization", bearer(rider.token()))
						.header("Idempotency-Key", UUID.randomUUID())
						.contentType(MediaType.APPLICATION_JSON)
						.content(rescueBody(otherVehicleId, "ATV", 43.4516, -80.4925)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RIDER_VEHICLE_NOT_FOUND"));
	}

	@Test
	void postgisDispatchOfferProtectsContactAndAcceptAtomicallyAssignsOperator() throws Exception {
		Session operator = registerOperator();
		configureOperator(operator);
		Session rider = registerRider("+15195550199");
		UUID vehicleId = createVehicle(rider.token(), "MOTORCYCLE");

		String created = mockMvc.perform(post("/v1/rescue-requests")
						.header("Authorization", bearer(rider.token()))
						.header("Idempotency-Key", UUID.randomUUID())
						.contentType(MediaType.APPLICATION_JSON)
						.content(rescueBody(vehicleId, "MOTORCYCLE", 43.4516, -80.4925)))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		UUID jobId = UUID.fromString(objectMapper.readTree(created).get("jobId").asText());

		coordinator.processDueAttempts();

		String current = mockMvc.perform(get("/v1/operator/job-offers/current")
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.job.jobId").value(jobId.toString()))
				.andExpect(jsonPath("$.job.location.latitude").value(43.4516))
				.andExpect(jsonPath("$.job.riderContact").doesNotExist())
				.andReturn().getResponse().getContentAsString();
		UUID offerId = UUID.fromString(objectMapper.readTree(current).get("offerId").asText());

		CountDownLatch start = new CountDownLatch(1);
		CompletableFuture<String> firstAccept = CompletableFuture.supplyAsync(
				() -> acceptAfter(start, operator.userId(), offerId));
		CompletableFuture<String> secondAccept = CompletableFuture.supplyAsync(
				() -> acceptAfter(start, operator.userId(), offerId));
		start.countDown();
		assertThat(firstAccept.join()).isEqualTo("ACCEPTED");
		assertThat(secondAccept.join()).isEqualTo("ACCEPTED");

		mockMvc.perform(get("/v1/operator/jobs/active")
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("ACCEPTED"))
				.andExpect(jsonPath("$.riderContact.phone").value("+15195550199"));

		assertThat(jdbc.queryForObject("select availability_status from operators where user_id = ?",
				String.class, operator.userId())).isEqualTo("BUSY");
		assertThat(jdbc.queryForObject("select count(*) from job_status_history where job_id = ? and to_status = 'ACCEPTED'",
				Integer.class, jobId)).isEqualTo(1);
	}

	@Test
	void serviceZoneOwnershipAndReadinessKeepPaymentsMandatory() throws Exception {
		Session operator = registerOperator();
		mockMvc.perform(post("/v1/operator/service-zones")
						.header("Authorization", bearer(operator.token()))
						.contentType(MediaType.APPLICATION_JSON)
						.content(zoneBody()))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.geoJson.type").value("Polygon"))
				.andExpect(jsonPath("$.active").value(true));

		mockMvc.perform(put("/v1/operator/location")
						.header("Authorization", bearer(operator.token()))
						.contentType(MediaType.APPLICATION_JSON)
						.content(locationBody()))
				.andExpect(status().isOk());

		mockMvc.perform(get("/v1/operator/profile")
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.readiness.serviceZoneReady").value(true))
				.andExpect(jsonPath("$.readiness.locationReady").value(true))
				.andExpect(jsonPath("$.readiness.paymentsReady").value(false))
				.andExpect(jsonPath("$.readiness.readyToGoOnline").value(false));
	}

	@Test
	void declineTimeoutAndDeadlineContinueSequentiallyThenCreateOneEscalation() throws Exception {
		Session firstOperator = registerOperator();
		Session secondOperator = registerOperator();
		configureOperator(firstOperator);
		configureOperator(secondOperator);
		Session rider = registerRider("+15195550333");
		UUID vehicleId = createVehicle(rider.token(), "MOTORCYCLE");
		String created = mockMvc.perform(post("/v1/rescue-requests")
						.header("Authorization", bearer(rider.token()))
						.header("Idempotency-Key", UUID.randomUUID())
						.contentType(MediaType.APPLICATION_JSON)
						.content(rescueBody(vehicleId, "MOTORCYCLE", 43.4516, -80.4925)))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		UUID jobId = UUID.fromString(objectMapper.readTree(created).get("jobId").asText());

		coordinator.processDueAttempts();
		Session offeredFirst = currentOffer(firstOperator) != null ? firstOperator : secondOperator;
		Session waiting = offeredFirst == firstOperator ? secondOperator : firstOperator;
		JsonNode firstOffer = currentOffer(offeredFirst);
		Instant sentAt = Instant.parse(firstOffer.get("sentAt").asText());
		Instant expiresAt = Instant.parse(firstOffer.get("expiresAt").asText());
		assertThat(expiresAt).isEqualTo(sentAt.plusSeconds(120));

		mockMvc.perform(post("/v1/operator/job-offers/{offerId}/decline", firstOffer.get("offerId").asText())
						.header("Authorization", bearer(offeredFirst.token()))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reason\":\"TOO_FAR\"}"))
				.andExpect(status().isNoContent());
		mockMvc.perform(get("/v1/jobs/{jobId}", jobId)
						.header("Authorization", bearer(offeredFirst.token())))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
		coordinator.processDueAttempts();
		JsonNode secondOffer = currentOffer(waiting);
		assertThat(secondOffer).isNotNull();

		jdbc.update("""
				update dispatch_offers set expires_at = now() - interval '1 second'
				where id = ?
				""", UUID.fromString(secondOffer.get("offerId").asText()));
		jdbc.update("""
				update dispatch_attempts set next_action_at = now() - interval '1 second'
				where job_id = ?
				""", jobId);
		coordinator.processDueAttempts();
		assertThat(jdbc.queryForObject("select status from jobs where id = ?", String.class, jobId))
				.isEqualTo("DISPATCHING");

		jdbc.update("""
				update dispatch_attempts
				set deadline_at = now() - interval '1 second', next_action_at = now() - interval '1 second'
				where job_id = ?
				""", jobId);
		coordinator.processDueAttempts();
		coordinator.processDueAttempts();
		assertThat(jdbc.queryForObject("select status from jobs where id = ?", String.class, jobId))
				.isEqualTo("NO_OPERATOR_AVAILABLE");
		assertThat(jdbc.queryForObject("""
				select count(*) from dispatch_escalations
				where job_id = ? and escalation_type = 'NO_OPERATOR_AVAILABLE'
				""", Integer.class, jobId)).isEqualTo(1);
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
		JsonNode json = objectMapper.readTree(response);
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
		return UUID.fromString(objectMapper.readTree(response).get("id").asText());
	}

	private String rescueBody(UUID vehicleId, String vehicleType, double latitude, double longitude) {
		return """
				{
				  "vehicleId":"%s",
				  "vehicleType":"%s",
				  "situationType":"MECHANICAL_BREAKDOWN",
				  "notes":"Bike will not start.",
				  "location":{"latitude":%s,"longitude":%s,"accuracyMeters":12}
				}
				""".formatted(vehicleId, vehicleType, latitude, longitude);
	}

	private String zoneBody() {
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

	private String locationBody() {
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
		return body == null || body.isBlank() ? null : objectMapper.readTree(body);
	}

	private String acceptAfter(CountDownLatch start, UUID userId, UUID offerId) {
		try {
			start.await();
			return offerService.accept(userId, offerId).job().status().name();
		}
		catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(exception);
		}
	}

	private static String bearer(String token) {
		return "Bearer " + token;
	}

	private record Session(String token, UUID userId) {
	}
}
