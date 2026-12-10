package com.trailrescue.api.riders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
class RiderControllerIntegrationTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ObjectMapper objectMapper;

	@Test
	void riderCanUpdateProfileAndManageVehicles() throws Exception {
		String accessToken = register("RIDER");

		mockMvc.perform(put("/v1/rider/profile")
						.header("Authorization", "Bearer " + accessToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "fullName": "Updated Rider",
								  "phone": "+15195550199",
								  "emergencyContactName": "Morgan Rider",
								  "emergencyContactPhone": "+15195550200"
								}
								"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.fullName").value("Updated Rider"))
				.andExpect(jsonPath("$.emergencyContactName").value("Morgan Rider"));

		String vehicleResponse = mockMvc.perform(post("/v1/rider/vehicles")
						.header("Authorization", "Bearer " + accessToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "type": "DIRT_BIKE",
								  "make": "Honda",
								  "model": "CRF300L",
								  "year": 2024,
								  "color": "Red"
								}
								"""))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.type").value("DIRT_BIKE"))
				.andReturn()
				.getResponse()
				.getContentAsString();
		String vehicleId = objectMapper.readTree(vehicleResponse).get("id").asText();

		mockMvc.perform(get("/v1/rider/profile")
						.header("Authorization", "Bearer " + accessToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.vehicles.length()").value(1))
				.andExpect(jsonPath("$.vehicles[0].model").value("CRF300L"));

		mockMvc.perform(put("/v1/rider/vehicles/{vehicleId}", vehicleId)
						.header("Authorization", "Bearer " + accessToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "type": "MOTORCYCLE",
								  "make": "Honda",
								  "model": "CRF300L Rally",
								  "year": 2025,
								  "color": "White"
								}
								"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.type").value("MOTORCYCLE"))
				.andExpect(jsonPath("$.year").value(2025));

		mockMvc.perform(delete("/v1/rider/vehicles/{vehicleId}", vehicleId)
						.header("Authorization", "Bearer " + accessToken))
				.andExpect(status().isNoContent());

		mockMvc.perform(get("/v1/rider/profile")
						.header("Authorization", "Bearer " + accessToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.vehicles").isEmpty());
	}

	@Test
	void operatorCannotAccessRiderProfile() throws Exception {
		String accessToken = register("OPERATOR");
		mockMvc.perform(get("/v1/rider/profile")
						.header("Authorization", "Bearer " + accessToken))
				.andExpect(status().isForbidden());
	}

	private String register(String role) throws Exception {
		String response = mockMvc.perform(post("/v1/auth/register")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "role": "%s",
								  "email": "%s-%s@example.com",
								  "password": "correct horse battery staple",
								  "fullName": "Profile Test",
								  "phone": "+15195550123",
								  "businessName": "Trail Recovery",
								  "regionCode": "CA-ON"
								}
								""".formatted(role, role.toLowerCase(), UUID.randomUUID())))
				.andExpect(status().isCreated())
				.andReturn()
				.getResponse()
				.getContentAsString();
		JsonNode json = objectMapper.readTree(response);
		return json.get("accessToken").asText();
	}
}
