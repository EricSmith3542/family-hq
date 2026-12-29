package org.familyhq.reminders;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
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

/** Uses the same requests as the web app, up to the point where a notification is queued. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "family-hq.made-up-people=true", "family-hq.push.check-every=1h",
				"family-hq.reminders.check-every=1h" })
@Import(TestDatabase.class)
class ReminderTests {

	private static final String DEVICE_KEY = "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4";

	private static final String AUTH = "BTBZMqHH6r4Tts7J_aSIgg";

	@LocalServerPort
	private int port;

	@Autowired
	private Reminders reminders;

	@Autowired
	private JdbcClient jdbc;

	private RestTestClient client;

	private final UUID bins = UUID.randomUUID();

	@BeforeEach
	void setUp() {
		client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
		jdbc.sql("DELETE FROM push_subscription").update();
		jdbc.sql("DELETE FROM reminder").update();
		turnOn("Alex", "https://fcm.googleapis.com/fcm/send/alex").expectStatus().isNoContent();
	}

	@Test
	void sendsAReminderOnceWhenItIsDue() {
		add("Alex", 60).expectStatus().isNoContent();
		reminders.sendDue();
		assertThat(queued()).isEmpty();

		makeDue();
		reminders.sendDue();
		reminders.sendDue();
		assertThat(queued()).singleElement().asString().contains("Bins", "/?as=alex&reminder=" + bins);
	}

	@Test
	void isDueAfterTheChosenNumberOfSeconds() {
		add("Alex", 5405).expectStatus().isNoContent();

		assertThat(jdbc.sql("SELECT extract(epoch FROM due_at - now()) FROM reminder").query(Double.class).single())
				.isBetween(5375.0, 5406.0);
	}

	@Test
	void refusesATimeThatIsMissingOrOutOfRange() {
		add("Alex", 0).expectStatus().isBadRequest();
		add("Alex", 367 * 24 * 60 * 60).expectStatus().isBadRequest();
		post("Alex", "/api/reminders", Map.of("id", bins, "title", "Bins")).expectStatus().isBadRequest();
	}

	@Test
	void sendsASnoozedReminderAgain() {
		add("Alex", 60);
		makeDue();
		reminders.sendDue();
		post("Alex", "/api/reminders/" + bins + "/snooze", Map.of("minutes", 10)).expectStatus().isNoContent();
		reminders.sendDue();
		assertThat(queued()).hasSize(1);

		makeDue();
		reminders.sendDue();
		assertThat(queued()).hasSize(2);
	}

	@Test
	void doesNotSendAReminderThatIsDone() {
		add("Alex", 60);
		makeDue();
		post("Alex", "/api/reminders/" + bins + "/done", Map.of()).expectStatus().isNoContent();
		reminders.sendDue();

		assertThat(queued()).isEmpty();
		post("Alex", "/api/reminders/" + bins + "/snooze", Map.of("minutes", 1)).expectStatus().isNotFound();
	}

	@Test
	void nobodyCanSeeOrChangeAnotherPersonsReminder() {
		add("Alex", 60);

		client.get().uri("/api/reminders").header("Authorization", "Bearer " + tokenFor("Sam")).exchange()
				.expectStatus().isOk().expectBody().json("[]");
		post("Sam", "/api/reminders/" + bins + "/snooze", Map.of("minutes", 1)).expectStatus().isNotFound();
		post("Sam", "/api/reminders/" + bins + "/done", Map.of()).expectStatus().isNotFound();
		client.get().uri("/api/reminders").exchange().expectStatus().isUnauthorized();
		client.get().uri("/api/notifications/key").exchange().expectStatus().isUnauthorized();
	}

	@Test
	void refusesDevicesThatAreNotAtAKnownPushService() {
		turnOn("Alex", "https://127.0.0.1/inside-the-house").expectStatus().isBadRequest();
		turnOn("Alex", "http://database:5432/").expectStatus().isBadRequest();
		turnOn("Alex", "not an address").expectStatus().isBadRequest();
	}

	@Test
	void refusesDeviceKeysThatAreNotReal() {
		String notOnTheCurve = "BAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAE";
		for (String key : List.of("", "not base64!", "AAAA", notOnTheCurve)) {
			post("Alex", "/api/notifications/turn-on", Map.of("endpoint", "https://fcm.googleapis.com/x", "keys",
					Map.of("p256dh", key, "auth", AUTH))).expectStatus().isBadRequest();
		}
	}

	@Test
	void onlyTheOwnerCanTurnADeviceOff() {
		Map<String, Object> device = Map.of("endpoint", "https://fcm.googleapis.com/fcm/send/alex");
		post("Sam", "/api/notifications/turn-off", device).expectStatus().isNoContent();
		assertThat(devices()).isEqualTo(1);
		post("Alex", "/api/notifications/turn-off", device).expectStatus().isNoContent();
		assertThat(devices()).isZero();
	}

	private RestTestClient.ResponseSpec add(String person, int inSeconds) {
		return post(person, "/api/reminders", Map.of("id", bins, "title", "Bins", "inSeconds", inSeconds));
	}

	private RestTestClient.ResponseSpec turnOn(String person, String endpoint) {
		return post(person, "/api/notifications/turn-on",
				Map.of("endpoint", endpoint, "keys", Map.of("p256dh", DEVICE_KEY, "auth", AUTH)));
	}

	private RestTestClient.ResponseSpec post(String person, String path, Map<String, ?> body) {
		return client.post().uri(path).header("Authorization", "Bearer " + tokenFor(person))
				.contentType(MediaType.APPLICATION_JSON).body(body).exchange();
	}

	private void makeDue() {
		jdbc.sql("UPDATE reminder SET due_at = now()").update();
	}

	private List<String> queued() {
		return jdbc.sql("SELECT content FROM push_message").query(String.class).list();
	}

	private int devices() {
		return jdbc.sql("SELECT count(*) FROM push_subscription").query(Integer.class).single();
	}

	@SuppressWarnings("unchecked")
	private String tokenFor(String name) {
		return (String) client.post().uri("/api/made-up-people/token?name=" + name).exchange()
				.expectBody(Map.class).returnResult().getResponseBody().get("token");
	}

}
