package org.familyhq.subscriptions;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.familyhq.TestDatabase;
import org.familyhq.TestPeople;
import org.familyhq.TestPeople.Browser;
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
		properties = "family-hq.subscriptions.check-every=1h")
@Import({ TestDatabase.class, TestPeople.class })
class SubscriptionEndpointTests {

	private static final Map<String, Object> SATURDAYS = Map.of("repeats", "WEEKLY", "dayOfWeek", 6, "timeOfDay",
			"09:30", "timeZone", "America/Denver");

	private static final List<String> ACTIONS = List.of("confirm", "remove", "restore", "share");

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcClient jdbc;

	private RestTestClient client;

	private Browser alex;

	private Browser sam;

	/** Found in Alex's email. */
	private final UUID streamly = UUID.randomUUID();

	@BeforeEach
	void setUp() {
		client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
		for (String table : List.of("device", "email_scan", "subscription")) {
			jdbc.sql("DELETE FROM " + table).update();
		}
		jdbc.sql("""
				INSERT INTO subscription (id, owner_id, private_to, name, active, sender, last_email_at)
				VALUES (:id, :alex, :alex, 'Streamly', true, 'billing@streamly.example', now())
				""").param("id", streamly).param("alex", TestPeople.ALEX).update();
		alex = Browser.signIn(client, "Alex");
		sam = Browser.signIn(client, "Sam");
	}

	@Test
	void nobodyElseCanTouchAPrivateOne() {
		for (String action : ACTIONS) {
			act(sam, action, 1).expectStatus().isNotFound();
		}
		act(alex, "remove", 1).expectStatus().isNoContent();
		// Removing it does not reveal it either.
		for (String action : ACTIONS) {
			act(sam, action, 2).expectStatus().isNotFound();
		}
		assertThat(version()).isEqualTo(2);
		assertThat(removedBy()).isEqualTo("Alex");

		act(alex, "restore", 2).expectStatus().isNoContent();
		act(sam, "remove", 3).expectStatus().isNotFound();
	}

	@Test
	void aSharedOneCanBeChangedByAnyoneAndStaysShared() {
		act(alex, "share", 1).expectStatus().isNoContent();
		act(sam, "confirm", 2).expectStatus().isNoContent();
		act(sam, "remove", 3).expectStatus().isNoContent();
		assertThat(removedBy()).isEqualTo("Sam");

		act(alex, "restore", 4).expectStatus().isNoContent();
		assertThat(removedBy()).isNull();
		act(sam, "share", 5).expectStatus().isNoContent();
		assertThat(jdbc.sql("SELECT private_to IS NULL AND owner_id = ? FROM subscription").param(TestPeople.ALEX)
				.query(Boolean.class).single()).isTrue();
	}

	@Test
	void nothingIsRemovedByAPersonWhoHasNotSeenTheLatestChange() {
		act(alex, "share", 1);
		act(sam, "confirm", 2);

		act(alex, "remove", 2).expectStatus().isEqualTo(409);
		assertThat(removedBy()).isNull();
	}

	@Test
	void eachPersonSeesAndChangesOnlyTheirOwnScan() {
		alex.post("/api/email-scan/schedule", SATURDAYS).expectStatus().isNoContent();
		alex.post("/api/email-scan/start", Map.of()).expectStatus().isNoContent();

		alex.get("/api/email-scan").expectBody()
				.jsonPath("$.schedule.repeats").isEqualTo("WEEKLY")
				.jsonPath("$.schedule.dayOfWeek").isEqualTo(6)
				.jsonPath("$.schedule.timeZone").isEqualTo("America/Denver")
				.jsonPath("$.nextScanAt").isNotEmpty()
				.jsonPath("$.aiSetUp").isEqualTo(false);
		sam.get("/api/email-scan").expectBody()
				.jsonPath("$.schedule.repeats").isEqualTo("OFF")
				.jsonPath("$.nextScanAt").isEmpty();

		sam.post("/api/email-scan/schedule", Map.of("repeats", "OFF", "dayOfWeek", 1, "timeOfDay", "07:00", "timeZone",
				"UTC")).expectStatus().isNoContent();
		alex.get("/api/email-scan").expectBody().jsonPath("$.schedule.repeats").isEqualTo("WEEKLY");
	}

	@Test
	void refusesAScheduleThatMakesNoSense() {
		alex.post("/api/email-scan/schedule",
				Map.of("repeats", "WEEKLY", "dayOfWeek", 8, "timeOfDay", "09:30", "timeZone", "America/Denver"))
				.expectStatus().isBadRequest();
		alex.post("/api/email-scan/schedule",
				Map.of("repeats", "DAILY", "dayOfWeek", 1, "timeOfDay", "09:30", "timeZone", "Mars/Crater"))
				.expectStatus().isBadRequest();
	}

	@Test
	void aSignedOutDeviceGetsNothing() {
		jdbc.sql("DELETE FROM device WHERE id = ?").param(alex.deviceId).update();

		for (String action : ACTIONS) {
			act(alex, action, 1).expectStatus().isUnauthorized();
		}
		alex.get("/api/email-scan").expectStatus().isUnauthorized();
		alex.post("/api/email-scan/schedule", SATURDAYS).expectStatus().isUnauthorized();
		alex.post("/api/email-scan/start", Map.of()).expectStatus().isUnauthorized();
		client.post().uri("/api/subscriptions/{id}/remove", streamly).contentType(MediaType.APPLICATION_JSON)
				.body(Map.of("version", 1)).exchange().expectStatus().isUnauthorized();

		assertThat(version()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM email_scan").query(Integer.class).single()).isZero();
	}

	private int version() {
		return jdbc.sql("SELECT version FROM subscription").query(Integer.class).single();
	}

	private String removedBy() {
		return jdbc.sql("SELECT m.name FROM subscription s LEFT JOIN household_member m ON m.id = s.removed_by")
				.query(String.class).list().getFirst();
	}

	private RestTestClient.ResponseSpec act(Browser person, String action, int version) {
		return person.post("/api/subscriptions/" + streamly + "/" + action, Map.of("version", version));
	}

}
