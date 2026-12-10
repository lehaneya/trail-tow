package com.trailrescue.api.satellite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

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

		@Bean
		@Primary
		SatelliteSmsSender satelliteSmsSender() {
			return message -> {
				if (message.to().equals("+15195550999")) {
					throw new SatelliteSmsDeliveryException("Simulated satellite SMS delivery failure.");
				}
				return new SatelliteSmsSender.SmsSendResult("SMTEST-" + message.jobId());
			};
		}
	}
}
