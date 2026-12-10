package com.trailrescue.api.auth;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import com.trailrescue.api.users.UserEntity;
import com.trailrescue.api.users.UserRole;
import com.trailrescue.api.users.UserStatus;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class PostmarkPasswordResetNotifierTests {

	private static final EmailProperties PROPERTIES = new EmailProperties(
			"postmark",
			"server-token",
			"TrailRescue <support@example.com>",
			"https://app.trailrescue.example/reset-password",
			"outbound");

	@Test
	void sendsPasswordResetThroughPostmarkWithoutTrackingTheTokenLink() {
		RestClient.Builder builder = RestClient.builder();
		MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
		PostmarkPasswordResetNotifier notifier = new PostmarkPasswordResetNotifier(builder, PROPERTIES);

		server.expect(once(), requestTo("https://api.postmarkapp.com/email"))
				.andExpect(method(HttpMethod.POST))
				.andExpect(header("X-Postmark-Server-Token", "server-token"))
				.andExpect(jsonPath("$.From").value("TrailRescue <support@example.com>"))
				.andExpect(jsonPath("$.To").value("rider@example.com"))
				.andExpect(jsonPath("$.TextBody").value(
						org.hamcrest.Matchers.containsString("token=reset-token")))
				.andExpect(jsonPath("$.TrackOpens").value(false))
				.andExpect(jsonPath("$.TrackLinks").value("None"))
				.andExpect(jsonPath("$.MessageStream").value("outbound"))
				.andRespond(withSuccess("""
						{"ErrorCode":0,"Message":"OK","MessageID":"message-id"}
						""", MediaType.APPLICATION_JSON));

		notifier.sendPasswordReset(user(), "reset-token");

		server.verify();
	}

	@Test
	void convertsPostmarkApiRejectionsIntoDeliveryFailures() {
		RestClient.Builder builder = RestClient.builder();
		MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
		PostmarkPasswordResetNotifier notifier = new PostmarkPasswordResetNotifier(builder, PROPERTIES);

		server.expect(once(), requestTo("https://api.postmarkapp.com/email"))
				.andRespond(withSuccess("""
						{"ErrorCode":300,"Message":"Invalid email request"}
						""", MediaType.APPLICATION_JSON));

		assertThatThrownBy(() -> notifier.sendPasswordReset(user(), "reset-token"))
				.isInstanceOf(PasswordResetDeliveryException.class)
				.hasMessageContaining("Invalid email request");

		server.verify();
	}

	private static UserEntity user() {
		return new UserEntity(
				UUID.randomUUID(),
				"rider@example.com",
				"password-hash",
				null,
				"Jamie Rider",
				UserStatus.ACTIVE,
				Set.of(UserRole.RIDER),
				Instant.parse("2026-06-24T12:00:00Z"));
	}
}
