package org.familyhq.subscriptions;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;

import org.familyhq.TestDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.RestTestClient;

/** What each person may see and do. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "family-hq.made-up-people=true", "family-hq.subscriptions.check-every=1h" })
@Import(TestDatabase.class)
class SubscriptionEndpointTests {

	private static final UUID ALEX_ID = UUID.fromString("00000000-0000-4000-8000-00000000000a");

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcClient jdbc;

	private RestTestClient client;

	/** Found in Alex's email. */
	private final UUID streamly = UUID.randomUUID();

	@BeforeEach
	void setUp() {
		client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
		jdbc.sql("DELETE FROM subscription").update();
		jdbc.sql("""
				INSERT INTO subscription (id, owner_id, name, active, sender, last_email_at)
				VALUES (?, ?, 'Streamly', true, 'billing@streamly.example', now())
				""").params(streamly, ALEX_ID).update();
	}

	@Test
	void nobodyElseCanTouchAPrivateOne() {
		for (String action : new String[] { "confirm", "remove", "restore" }) {
			act("Sam", action, Map.of("version", 1)).expectStatus().isNotFound();
		}
		act("Sam", "share", Map.of("version", 1, "shared", true)).expectStatus().isNotFound();
		client.post().uri("/api/subscriptions/{id}/remove", streamly).contentType(MediaType.APPLICATION_JSON)
				.body(Map.of("version", 1)).exchange().expectStatus().isUnauthorized();

		assertThat(jdbc.sql("SELECT version FROM subscription").query(Integer.class).single()).isEqualTo(1);
	}

	@Test
	void aSharedOneCanBeChangedByAnyoneButUnsharedOnlyByItsOwner() {
		act("Alex", "share", Map.of("version", 1, "shared", true)).expectStatus().isNoContent();
		act("Sam", "confirm", Map.of("version", 2)).expectStatus().isNoContent();
		act("Sam", "share", Map.of("version", 3, "shared", false)).expectStatus().isForbidden();
		act("Sam", "remove", Map.of("version", 3)).expectStatus().isNoContent();
		assertThat(removedBy()).isEqualTo("Sam");

		act("Alex", "restore", Map.of("version", 4)).expectStatus().isNoContent();
		assertThat(removedBy()).isNull();
	}

	@Test
	void nothingIsRemovedByAPersonWhoHasNotSeenTheLatestChange() {
		act("Alex", "share", Map.of("version", 1, "shared", true));
		act("Sam", "confirm", Map.of("version", 2));

		act("Alex", "remove", Map.of("version", 2)).expectStatus().isEqualTo(409);
		assertThat(removedBy()).isNull();
	}

	@Test
	void savesAScheduleForThePersonInTheToken() {
		post("Alex", "/api/email-scan/schedule",
				Map.of("repeats", "WEEKLY", "dayOfWeek", 6, "timeOfDay", "09:30", "timeZone", "America/Denver"))
				.expectStatus().isNoContent();

		client.get().uri("/api/email-scan").header("Authorization", bearer("Alex")).exchange().expectBody()
				.jsonPath("$.schedule.repeats").isEqualTo("WEEKLY")
				.jsonPath("$.schedule.dayOfWeek").isEqualTo(6)
				.jsonPath("$.schedule.timeZone").isEqualTo("America/Denver")
				.jsonPath("$.nextScanAt").isNotEmpty()
				.jsonPath("$.aiSetUp").isEqualTo(false);
		client.get().uri("/api/email-scan").header("Authorization", bearer("Sam")).exchange().expectBody()
				.jsonPath("$.schedule.repeats").isEqualTo("OFF");
	}

	@Test
	void refusesAScheduleThatMakesNoSense() {
		post("Alex", "/api/email-scan/schedule",
				Map.of("repeats", "WEEKLY", "dayOfWeek", 8, "timeOfDay", "09:30", "timeZone", "America/Denver"))
				.expectStatus().isBadRequest();
		post("Alex", "/api/email-scan/schedule",
				Map.of("repeats", "DAILY", "dayOfWeek", 1, "timeOfDay", "09:30", "timeZone", "Mars/Crater"))
				.expectStatus().isBadRequest();
	}

	private String removedBy() {
		return jdbc.sql("SELECT m.name FROM subscription s LEFT JOIN household_member m ON m.id = s.removed_by")
				.query(String.class).list().getFirst();
	}

	private RestTestClient.ResponseSpec act(String person, String action, Map<String, Object> body) {
		return post(person, "/api/subscriptions/" + streamly + "/" + action, body);
	}

	private RestTestClient.ResponseSpec post(String person, String path, Map<String, Object> body) {
		return client.post().uri(path).header("Authorization", bearer(person)).contentType(MediaType.APPLICATION_JSON)
				.body(body).exchange();
	}

	private String bearer(String name) {
		return "Bearer " + client.post().uri("/api/made-up-people/token?name=" + name).exchange()
				.expectBody(Map.class).returnResult().getResponseBody().get("token");
	}

}
