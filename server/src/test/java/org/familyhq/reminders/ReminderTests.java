package org.familyhq.reminders;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.familyhq.TestDatabase;
import org.familyhq.TestPeople;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.RestTestClient;

/** Uses the same requests as the web app, up to the point where a notification is queued. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "family-hq.push.check-every=1h",
				"family-hq.reminders.check-every=1h" })
@Import({ TestDatabase.class, TestPeople.class })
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

	private Map<String, TestPeople.Browser> browsers;

	private final UUID bins = UUID.randomUUID();

	@BeforeEach
	void setUp() {
		client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
		jdbc.sql("DELETE FROM push_subscription").update();
		jdbc.sql("DELETE FROM reminder").update();
		browsers = Map.of("Alex", TestPeople.Browser.signIn(client, "Alex"), "Sam",
				TestPeople.Browser.signIn(client, "Sam"));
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
		assertThat(queued()).singleElement().asString().contains("Bins", "/?reminder=" + bins);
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
		post("Alex", "/api/reminders", Map.of("id", bins, "title", "Bins", "isPrivate", false)).expectStatus().isBadRequest();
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
	void nobodyCanSeeOrChangeAnotherPersonsPrivateReminder() {
		addPrivate("Alex");

		browsers.get("Sam").get("/api/reminders")
				.expectStatus().isOk().expectBody().json("[]");
		post("Sam", "/api/reminders/" + bins + "/snooze", Map.of("minutes", 1)).expectStatus().isNotFound();
		post("Sam", "/api/reminders/" + bins + "/done", Map.of()).expectStatus().isNotFound();
		client.get().uri("/api/reminders").exchange().expectStatus().isUnauthorized();
		client.get().uri("/api/notifications/key").exchange().expectStatus().isUnauthorized();
	}

	@Test
	void everyoneIsRemindedOfASharedReminderAndCanFinishIt() {
		turnOn("Sam", "https://fcm.googleapis.com/fcm/send/sam");
		add("Alex", 60);
		makeDue();
		reminders.sendDue();
		assertThat(queued()).hasSize(2);

		browsers.get("Sam").get("/api/reminders").expectStatus().isOk().expectBody()
				.jsonPath("$[0].addedBy").isEqualTo("Alex").jsonPath("$[0].isPrivate").isEqualTo(false)
				.jsonPath("$[0].isForSubscription").isEqualTo(false);
		post("Sam", "/api/reminders/" + bins + "/done", Map.of()).expectStatus().isNoContent();
		browsers.get("Alex").get("/api/reminders").expectBody().json("[]");
	}

	@Test
	void onlyItsOwnerIsRemindedOfAPrivateReminder() {
		turnOn("Sam", "https://fcm.googleapis.com/fcm/send/sam");
		addPrivate("Alex");
		makeDue();
		reminders.sendDue();

		assertThat(jdbc.sql("SELECT endpoint FROM push_message m JOIN push_subscription s ON s.id = subscription_id")
				.query(String.class).list()).containsExactly("https://fcm.googleapis.com/fcm/send/alex");
	}

	@Test
	void signingADeviceOutStopsItsNotifications() {
		add("Alex", 60);
		makeDue();
		reminders.sendDue();
		assertThat(queued()).hasSize(1);

		post("Sam", "/api/devices/" + browsers.get("Alex").deviceId + "/sign-out",
				Map.of("password", TestPeople.PASSWORD)).expectStatus().isNoContent();
		assertThat(devices()).isZero();
		assertThat(queued()).isEmpty();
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
		return post(person, "/api/reminders", Map.of("id", bins, "title", "Bins", "inSeconds", inSeconds,
				"isPrivate", false));
	}

	private void addPrivate(String person) {
		post(person, "/api/reminders", Map.of("id", bins, "title", "Bins", "inSeconds", 60, "isPrivate", true))
				.expectStatus().isNoContent();
	}

	private RestTestClient.ResponseSpec turnOn(String person, String endpoint) {
		return post(person, "/api/notifications/turn-on",
				Map.of("endpoint", endpoint, "keys", Map.of("p256dh", DEVICE_KEY, "auth", AUTH)));
	}

	private RestTestClient.ResponseSpec post(String person, String path, Map<String, ?> body) {
		return browsers.get(person).post(path, body);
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

}
