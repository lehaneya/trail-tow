package com.trailrescue.api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class AuthControllerIntegrationTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ObjectMapper objectMapper;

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
}
