package com.trailrescue.api.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import com.trailrescue.api.dispatch.DispatchCoordinator;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * QA coverage for Milestone 4A races and acceptance criteria not covered by
 * {@link Milestone4aPostgisIntegrationTests}. Interleavings are forced deterministically by holding the
 * job row lock on a separate connection until every competing request is blocked on it.
 */
@SpringBootTest(properties = {
		"trailrescue.dispatch.scheduler-delay=60000",
		"trailrescue.dispatch.dispatch-deadline=PT5M",
		"trailrescue.dispatch.offer-ttl=PT2M",
		"trailrescue.dispatch.location-max-age=PT10M",
		"trailrescue.tracking.assumed-speed-kmh=30"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TRAILRESCUE_POSTGIS_TEST_URL", matches = ".+")
class Milestone4aConcurrencyPostgisIntegrationTests {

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
	DataSource dataSource;

	@Autowired
	DispatchCoordinator coordinator;

	private final ExecutorService executor = Executors.newFixedThreadPool(4);

	@BeforeEach
	void cleanDatabase() {
		jdbc.execute("""
				truncate table audit_events, password_reset_tokens, refresh_tokens, dispatch_escalations,
				    dispatch_attempts, dispatch_offers, notifications, satellite_messages, job_status_history, jobs,
				    operator_locations, operator_service_zones, operator_capabilities, operators,
				    rider_vehicles, riders, user_roles, users restart identity cascade
				""");
	}

	@AfterEach
	void stopExecutor() {
		executor.shutdownNow();
	}

	@Test
	void completeWinsRaceAgainstRiderCancelAndOperatorIsReleasedOnce() throws Exception {
		Fixture fixture = arrivedJob();

		List<Outcome> outcomes = raceWhileJobLocked(fixture.jobId(),
				completeRequest(fixture),
				cancelRequest(fixture.rider(), fixture.jobId()));

		assertThat(outcomes.get(0).status()).as("complete").isEqualTo(200);
		assertThat(outcomes.get(1).status()).as("cancel").isEqualTo(409);
		assertThat(outcomes.get(1).code()).isEqualTo("JOB_INVALID_STATE");
		assertTerminal(fixture, "COMPLETED");
	}

	@Test
	void riderCancelWinsRaceAgainstCompleteAndOperatorIsReleasedOnce() throws Exception {
		Fixture fixture = arrivedJob();

		List<Outcome> outcomes = raceWhileJobLocked(fixture.jobId(),
				cancelRequest(fixture.rider(), fixture.jobId()),
				completeRequest(fixture));

		assertThat(outcomes.get(0).status()).as("cancel").isEqualTo(200);
		assertThat(outcomes.get(1).status()).as("complete").isEqualTo(409);
		assertThat(outcomes.get(1).code()).isEqualTo("JOB_INVALID_STATE");
		assertTerminal(fixture, "CANCELLED");
		assertThat(jdbc.queryForObject("select completed_at is null and completion_notes is null from jobs where id = ?",
				Boolean.class, fixture.jobId())).isTrue();
	}

	@Test
	void concurrentDoubleCompleteIsIdempotentAndReleasesOnce() throws Exception {
		Fixture fixture = arrivedJob();

		List<Outcome> outcomes = raceWhileJobLocked(fixture.jobId(),
				completeRequest(fixture),
				completeRequest(fixture));

		assertThat(outcomes).extracting(Outcome::status).containsExactly(200, 200);
		assertTerminal(fixture, "COMPLETED");
	}

	/**
	 * Rider cancel locks the job first and then revokes offers; operator accept locks the offer first and
	 * then the job. With this interleaving the two transactions wait on each other. Both requests must
	 * still get a stable API response (one success, one 409), never an unhandled database error.
	 */
	@Test
	void riderCancelAndOperatorAcceptRaceProducesStableResponses() throws Exception {
		Session operator = registerOperator();
		configureOperator(operator);
		Session rider = registerRider(RIDER_PHONE);
		UUID jobId = createJob(rider, createVehicle(rider.token(), "MOTORCYCLE"));
		coordinator.processDueAttempts();
		JsonNode offer = currentOffer(operator);
		assertThat(offer).isNotNull();
		String offerId = offer.get("offerId").asText();

		List<Outcome> outcomes = raceWhileJobLocked(jobId,
				cancelRequest(rider, jobId),
				post("/v1/operator/job-offers/{offerId}/accept", offerId)
						.header("Authorization", bearer(operator.token())));

		assertThat(outcomes).as("no unhandled errors").allSatisfy(outcome -> assertThat(outcome.unhandled()).isNull());
		assertThat(outcomes).extracting(Outcome::status).containsExactlyInAnyOrder(200, 409);
		String finalStatus = jdbc.queryForObject("select status from jobs where id = ?", String.class, jobId);
		assertThat(finalStatus).isEqualTo("CANCELLED");
		assertThat(availability(operator)).isEqualTo("ONLINE");
	}

	@Test
	void retriedCompleteOfOldJobDoesNotReleaseOperatorFromNewJob() throws Exception {
		Fixture fixture = arrivedJob();
		mockMvc.perform(completeRequest(fixture)).andExpect(status().isOk());
		assertThat(availability(fixture.operator())).isEqualTo("ONLINE");

		Session secondRider = registerRider("+15195550412");
		UUID secondJobId = createJob(secondRider, createVehicle(secondRider.token(), "MOTORCYCLE"));
		coordinator.processDueAttempts();
		JsonNode offer = currentOffer(fixture.operator());
		assertThat(offer.get("job").get("jobId").asText()).isEqualTo(secondJobId.toString());
		mockMvc.perform(post("/v1/operator/job-offers/{offerId}/accept", offer.get("offerId").asText())
						.header("Authorization", bearer(fixture.operator().token())))
				.andExpect(status().isOk());
		assertThat(availability(fixture.operator())).isEqualTo("BUSY");

		mockMvc.perform(completeRequest(fixture))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COMPLETED"));
		mockMvc.perform(cancelRequest(fixture.rider(), fixture.jobId()))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("JOB_INVALID_STATE"));
		assertThat(availability(fixture.operator())).isEqualTo("BUSY");
		mockMvc.perform(get("/v1/operator/jobs/active").header("Authorization", bearer(fixture.operator().token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.jobId").value(secondJobId.toString()));
	}

	@Test
	void operatorLocationRejectsInvalidAndFuturePayloadsAndIgnoresOlderUpdates() throws Exception {
		Fixture fixture = arrivedJob();
		Instant capturedAt = Instant.parse(jdbc.queryForObject(
				"select to_char(captured_at at time zone 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"') from operator_locations",
				String.class));

		putLocation(fixture.operator(), 43.46, -80.48, 10, Instant.now().plus(Duration.ofMinutes(5)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_OPERATOR_LOCATION"));
		putLocation(fixture.operator(), 91, -80.48, 10, Instant.now())
				.andExpect(status().isBadRequest());
		putLocation(fixture.operator(), 43.46, -80.48, 0, Instant.now())
				.andExpect(status().isBadRequest());

		// Older (but in-range) update must not overwrite the newer stored location.
		putLocation(fixture.operator(), 43.99, -80.99, 10, capturedAt.minus(Duration.ofMinutes(1)));
		mockMvc.perform(get("/v1/rider/jobs/active").header("Authorization", bearer(fixture.rider().token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.tracking.latestLocation.latitude").value(43.45))
				.andExpect(jsonPath("$.tracking.latestLocation.longitude").value(-80.49));

		Instant newer = Instant.now();
		putLocation(fixture.operator(), 43.46, -80.48, 10, newer).andExpect(status().isOk());
		mockMvc.perform(get("/v1/rider/jobs/active").header("Authorization", bearer(fixture.rider().token())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.tracking.latestLocation.latitude").value(43.46))
				.andExpect(jsonPath("$.tracking.stale").value(false));
	}

	private void assertTerminal(Fixture fixture, String expectedStatus) {
		assertThat(jdbc.queryForObject("select status from jobs where id = ?", String.class, fixture.jobId()))
				.isEqualTo(expectedStatus);
		assertThat(jdbc.queryForObject("""
				select count(*) from job_status_history
				where job_id = ? and to_status in ('COMPLETED', 'CANCELLED')
				""", Integer.class, fixture.jobId())).isEqualTo(1);
		assertThat(jdbc.queryForObject("""
				select count(*) from audit_events
				where entity_id = ? and event_type = 'JOB_STATUS_CHANGED'
				  and metadata->>'toStatus' in ('COMPLETED', 'CANCELLED')
				""", Integer.class, fixture.jobId())).isEqualTo(1);
		assertThat(jdbc.queryForObject("""
				select count(*) from audit_events where event_type = 'OPERATOR_RELEASED' and metadata->>'jobId' = ?
				""", Integer.class, fixture.jobId().toString())).isEqualTo(1);
		assertThat(availability(fixture.operator())).isEqualTo("ONLINE");
	}

	/**
	 * Holds the job row lock, submits each request in order once the previous one is blocked on a lock,
	 * then releases the lock and returns the outcomes in submission order.
	 */
	private List<Outcome> raceWhileJobLocked(UUID jobId, MockHttpServletRequestBuilder... requests)
			throws Exception {
		List<Future<Outcome>> futures = new ArrayList<>();
		try (Connection holder = dataSource.getConnection()) {
			holder.setAutoCommit(false);
			try (PreparedStatement lock = holder.prepareStatement("select id from jobs where id = ? for update")) {
				lock.setObject(1, jobId);
				lock.executeQuery().close();
			}
			int waiters = 0;
			for (MockHttpServletRequestBuilder request : requests) {
				futures.add(executor.submit(() -> perform(request)));
				waitForLockWaiters(++waiters);
			}
			holder.commit();
		}
		List<Outcome> outcomes = new ArrayList<>();
		for (Future<Outcome> future : futures) {
			outcomes.add(future.get(30, TimeUnit.SECONDS));
		}
		return outcomes;
	}

	private Outcome perform(MockHttpServletRequestBuilder request) {
		try {
			var response = mockMvc.perform(request).andReturn().getResponse();
			String body = response.getContentAsString();
			String code = null;
			if (body != null && !body.isBlank() && response.getStatus() >= 400) {
				JsonNode node = json(body);
				code = node.has("code") ? node.get("code").asText() : null;
			}
			return new Outcome(response.getStatus(), code, null);
		}
		catch (Exception exception) {
			Throwable root = exception;
			while (root.getCause() != null) {
				root = root.getCause();
			}
			return new Outcome(-1, null, root.getClass().getSimpleName() + ": " + root.getMessage());
		}
	}

	private void waitForLockWaiters(int expected) throws InterruptedException {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (System.nanoTime() < deadline) {
			Integer waiting = jdbc.queryForObject("""
					select count(*) from pg_stat_activity
					where datname = current_database() and wait_event_type = 'Lock'
					""", Integer.class);
			if (waiting != null && waiting >= expected) {
				return;
			}
			Thread.sleep(20);
		}
		throw new AssertionError("Expected " + expected + " request(s) blocked on the job lock");
	}

	private Fixture arrivedJob() throws Exception {
		Session operator = registerOperator();
		configureOperator(operator);
		Session rider = registerRider(RIDER_PHONE);
		UUID jobId = createJob(rider, createVehicle(rider.token(), "MOTORCYCLE"));
		coordinator.processDueAttempts();
		JsonNode offer = currentOffer(operator);
		assertThat(offer).isNotNull();
		mockMvc.perform(post("/v1/operator/job-offers/{offerId}/accept", offer.get("offerId").asText())
						.header("Authorization", bearer(operator.token())))
				.andExpect(status().isOk());
		// Rider tracking only shares operator locations captured after acceptance (privacy rule M1).
		putLocation(operator, 43.45, -80.49, 10, Instant.now()).andExpect(status().isOk());
		for (String step : List.of("en-route", "arrived")) {
			mockMvc.perform(post("/v1/operator/jobs/{jobId}/" + step, jobId)
							.header("Authorization", bearer(operator.token())))
					.andExpect(status().isOk());
		}
		assertThat(availability(operator)).isEqualTo("BUSY");
		return new Fixture(rider, operator, jobId);
	}

	private MockHttpServletRequestBuilder completeRequest(Fixture fixture) {
		return post("/v1/operator/jobs/{jobId}/complete", fixture.jobId())
				.header("Authorization", bearer(fixture.operator().token()))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"notes\":\"Recovered.\"}");
	}

	private MockHttpServletRequestBuilder cancelRequest(Session rider, UUID jobId) {
		return post("/v1/jobs/{jobId}/cancel", jobId)
				.header("Authorization", bearer(rider.token()))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"reason\":\"RIDER_SELF_RECOVERED\"}");
	}

	private org.springframework.test.web.servlet.ResultActions putLocation(Session operator, double latitude,
			double longitude, double accuracy, Instant capturedAt) throws Exception {
		return mockMvc.perform(put("/v1/operator/location")
				.header("Authorization", bearer(operator.token()))
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"latitude":%s,"longitude":%s,"accuracyMeters":%s,"capturedAt":"%s"}
						""".formatted(latitude, longitude, accuracy, capturedAt)));
	}

	private UUID createJob(Session rider, UUID vehicleId) throws Exception {
		String created = mockMvc.perform(post("/v1/rescue-requests")
						.header("Authorization", bearer(rider.token()))
						.header("Idempotency-Key", UUID.randomUUID())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "vehicleId":"%s",
								  "vehicleType":"MOTORCYCLE",
								  "situationType":"MECHANICAL_BREAKDOWN",
								  "notes":"Bike will not start.",
								  "location":{"latitude":43.4516,"longitude":-80.4925,"accuracyMeters":12}
								}
								""".formatted(vehicleId)))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		return UUID.fromString(json(created).get("jobId").asText());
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
						.content("""
								{
								  "name":"Waterloo Trails",
								  "geoJson":{
								    "type":"Polygon",
								    "coordinates":[[[-81.0,43.0],[-80.0,43.0],[-80.0,44.0],[-81.0,44.0],[-81.0,43.0]]]
								  }
								}
								"""))
				.andExpect(status().isCreated());
		putLocation(operator, 43.45, -80.49, 10, Instant.now()).andExpect(status().isOk());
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
		return new Session(json.get("accessToken").asText(), UUID.fromString(json.get("user").get("id").asText()));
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

	private static String bearer(String token) {
		return "Bearer " + token;
	}

	private record Session(String token, UUID userId) {
	}

	private record Fixture(Session rider, Session operator, UUID jobId) {
	}

	private record Outcome(int status, String code, String unhandled) {
	}
}
