package com.trailrescue.api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.trailrescue.api.users.UserEntity;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Import(AuthControllerIntegrationTests.PasswordResetTestConfiguration.class)
class AuthControllerIntegrationTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private CapturingPasswordResetNotifier passwordResetNotifier;

	@Autowired
	private PasswordResetTokenRepository passwordResetTokenRepository;

	@Test
	void riderCanRegisterLoginAndRotateRefreshToken() throws Exception {
		String email = "rider-" + UUID.randomUUID() + "@example.com";
		String password = "correct horse battery staple";

		String registrationBody = """
				{
				  "role": "RIDER",
				  "email": "%s",
				  "password": "%s",
				  "fullName": "Jamie Rider",
				  "phone": "+15195550123"
				}
				""".formatted(email, password);

		String registrationResponse = mockMvc.perform(post("/v1/auth/register")
						.contentType(MediaType.APPLICATION_JSON)
						.content(registrationBody))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.accessToken").isNotEmpty())
				.andExpect(jsonPath("$.refreshToken").isNotEmpty())
				.andExpect(jsonPath("$.expiresInSeconds").value(900))
				.andExpect(jsonPath("$.user.email").value(email))
				.andExpect(jsonPath("$.user.roles[0]").value("RIDER"))
				.andReturn()
				.getResponse()
				.getContentAsString();

		JsonNode registrationJson = objectMapper.readTree(registrationResponse);
		String accessToken = registrationJson.get("accessToken").asText();

		mockMvc.perform(get("/v1/not-a-real-endpoint")
						.header("Authorization", "Bearer " + accessToken))
				.andExpect(status().isNotFound());

		String loginResponse = mockMvc.perform(post("/v1/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "email": "%s",
								  "password": "%s"
								}
								""".formatted(email.toUpperCase(), password)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.user.email").value(email))
				.andReturn()
				.getResponse()
				.getContentAsString();

		String refreshToken = objectMapper.readTree(loginResponse).get("refreshToken").asText();
		String refreshResponse = mockMvc.perform(post("/v1/auth/refresh")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(new RefreshBody(refreshToken))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.refreshToken").isNotEmpty())
				.andReturn()
				.getResponse()
				.getContentAsString();

		String rotatedRefreshToken = objectMapper.readTree(refreshResponse).get("refreshToken").asText();
		assertThat(rotatedRefreshToken).isNotEqualTo(refreshToken);

		mockMvc.perform(post("/v1/auth/refresh")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(new RefreshBody(refreshToken))))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
	}

	@Test
	void logoutRevokesRefreshTokenAndIsIdempotent() throws Exception {
		String email = "logout-" + UUID.randomUUID() + "@example.com";
		String registrationResponse = mockMvc.perform(post("/v1/auth/register")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "role": "RIDER",
								  "email": "%s",
								  "password": "correct horse battery staple",
								  "fullName": "Jamie Rider"
								}
								""".formatted(email)))
				.andExpect(status().isCreated())
				.andReturn()
				.getResponse()
				.getContentAsString();

		String refreshToken = objectMapper.readTree(registrationResponse).get("refreshToken").asText();
		String body = objectMapper.writeValueAsString(new RefreshBody(refreshToken));

		mockMvc.perform(post("/v1/auth/logout")
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isNoContent());

		mockMvc.perform(post("/v1/auth/refresh")
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));

		mockMvc.perform(post("/v1/auth/logout")
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isNoContent());
	}

	@Test
	void passwordResetIsOneTimeAndRevokesExistingSessions() throws Exception {
		String email = "reset-" + UUID.randomUUID() + "@example.com";
		String oldPassword = "correct horse battery staple";
		String newPassword = "a different secure password";
		String registrationResponse = mockMvc.perform(post("/v1/auth/register")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "role": "RIDER",
								  "email": "%s",
								  "password": "%s",
								  "fullName": "Jamie Rider"
								}
								""".formatted(email, oldPassword)))
				.andExpect(status().isCreated())
				.andReturn()
				.getResponse()
				.getContentAsString();
		String existingRefreshToken = objectMapper.readTree(registrationResponse).get("refreshToken").asText();

		mockMvc.perform(post("/v1/auth/forgot-password")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"email":"%s"}
								""".formatted(email.toUpperCase())))
				.andExpect(status().isNoContent());

		String resetToken = passwordResetNotifier.tokenFor(email);
		assertThat(resetToken).isNotBlank();

		String resetBody = """
				{
				  "token": "%s",
				  "password": "%s"
				}
				""".formatted(resetToken, newPassword);
		mockMvc.perform(post("/v1/auth/reset-password")
						.contentType(MediaType.APPLICATION_JSON)
						.content(resetBody))
				.andExpect(status().isNoContent());

		mockMvc.perform(post("/v1/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"email":"%s","password":"%s"}
								""".formatted(email, oldPassword)))
				.andExpect(status().isUnauthorized());

		mockMvc.perform(post("/v1/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"email":"%s","password":"%s"}
								""".formatted(email, newPassword)))
				.andExpect(status().isOk());

		mockMvc.perform(post("/v1/auth/refresh")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(new RefreshBody(existingRefreshToken))))
				.andExpect(status().isUnauthorized());

		mockMvc.perform(post("/v1/auth/reset-password")
						.contentType(MediaType.APPLICATION_JSON)
						.content(resetBody))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_PASSWORD_RESET_TOKEN"));
	}

	@Test
	void forgotPasswordDoesNotRevealUnknownAccounts() throws Exception {
		mockMvc.perform(post("/v1/auth/forgot-password")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"email":"missing-%s@example.com"}
								""".formatted(UUID.randomUUID())))
				.andExpect(status().isNoContent());
	}

	@Test
	void forgotPasswordDoesNotRevealDeliveryFailuresAndRemovesUndeliveredToken() throws Exception {
		String email = "delivery-failure-" + UUID.randomUUID() + "@example.com";
		mockMvc.perform(post("/v1/auth/register")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "role": "RIDER",
								  "email": "%s",
								  "password": "correct horse battery staple",
								  "fullName": "Jamie Rider"
								}
								""".formatted(email)))
				.andExpect(status().isCreated());

		long tokenCountBefore = passwordResetTokenRepository.count();
		passwordResetNotifier.failNextDeliveryFor(email);

		mockMvc.perform(post("/v1/auth/forgot-password")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"email":"%s"}
								""".formatted(email)))
				.andExpect(status().isNoContent());

		assertThat(passwordResetTokenRepository.count()).isEqualTo(tokenCountBefore);
		assertThat(passwordResetNotifier.tokenFor(email)).isNull();
	}

	@Test
	void duplicateEmailAndInvalidCredentialsReturnStableErrors() throws Exception {
		String email = "duplicate-" + UUID.randomUUID() + "@example.com";
		String registrationBody = """
				{
				  "role": "RIDER",
				  "email": "%s",
				  "password": "correct horse battery staple",
				  "fullName": "Jamie Rider"
				}
				""".formatted(email);

		mockMvc.perform(post("/v1/auth/register")
						.contentType(MediaType.APPLICATION_JSON)
						.content(registrationBody))
				.andExpect(status().isCreated());

		mockMvc.perform(post("/v1/auth/register")
						.contentType(MediaType.APPLICATION_JSON)
						.content(registrationBody))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("EMAIL_ALREADY_REGISTERED"));

		mockMvc.perform(post("/v1/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "email": "%s",
								  "password": "wrong password"
								}
								""".formatted(email)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
	}

	@Test
	void operatorRegistrationRequiresOperatorProfileFields() throws Exception {
		mockMvc.perform(post("/v1/auth/register")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "role": "OPERATOR",
								  "email": "operator-%s@example.com",
								  "password": "correct horse battery staple",
								  "fullName": "Alex Operator"
								}
								""".formatted(UUID.randomUUID())))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("OPERATOR_PROFILE_INCOMPLETE"));
	}

	private record RefreshBody(String refreshToken) {
	}

	@TestConfiguration
	static class PasswordResetTestConfiguration {

		@Bean
		@Primary
		CapturingPasswordResetNotifier capturingPasswordResetNotifier() {
			return new CapturingPasswordResetNotifier();
		}
	}

	static class CapturingPasswordResetNotifier implements PasswordResetNotifier {

		private final java.util.Map<String, String> tokens = new java.util.concurrent.ConcurrentHashMap<>();
		private final java.util.Set<String> failingEmails = java.util.concurrent.ConcurrentHashMap.newKeySet();

		@Override
		public void sendPasswordReset(UserEntity user, String rawToken) {
			if (failingEmails.remove(user.getEmail())) {
				throw new PasswordResetDeliveryException("Simulated delivery failure.");
			}
			tokens.put(user.getEmail(), rawToken);
		}

		String tokenFor(String email) {
			return tokens.get(email);
		}

		void failNextDeliveryFor(String email) {
			failingEmails.add(email);
		}
	}
}
