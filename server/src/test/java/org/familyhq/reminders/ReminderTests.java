package org.familyhq.reminders;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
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

	@Test
	void sendsARepeatingReminderAgainAtItsNextRoundEvenWhenIgnored() {
		addDaily("Alex", false);
		reminders.sendDue();
		assertThat(queued()).isEmpty();

		daysPass(1);
		reminders.sendDue();
		reminders.sendDue();
		assertThat(queued()).hasSize(1);

		daysPass(1);
		reminders.sendDue();
		assertThat(queued()).hasSize(2);
	}

	@Test
	void sendsMissedRoundsOnlyOnce() {
		addDaily("Alex", false);
		daysPass(10);
		reminders.sendDue();
		reminders.sendDue();

		assertThat(queued()).hasSize(1);
		assertThat(time("next_at")).isAfter(Instant.now());
		assertThat(time("due_at")).isBetween(Instant.now().minus(1, ChronoUnit.DAYS), Instant.now());
	}

	@Test
	void doneMovesARepeatingReminderOnOnlyOnce() {
		turnOn("Sam", "https://fcm.googleapis.com/fcm/send/sam");
		addDaily("Alex", false);
		Instant first = time("due_at");
		Instant second = time("next_at");

		done("Alex", second);
		done("Sam", second);

		assertThat(time("due_at")).isEqualTo(second).isEqualTo(first.plus(1, ChronoUnit.DAYS));
		assertThat(time("next_at")).isEqualTo(second.plus(1, ChronoUnit.DAYS));
		assertThat(jdbc.sql("SELECT count(*) FROM reminder WHERE done_at IS NULL").query(Integer.class).single())
				.isEqualTo(1);
		browsers.get("Alex").get("/api/reminders").expectBody()
				.jsonPath("$[0].repeatEvery").isEqualTo(1).jsonPath("$[0].repeatUnit").isEqualTo("DAYS")
				.jsonPath("$[0].nextAt").isEqualTo(time("next_at").toString());
	}

	@Test
	void snoozingDoesNotShiftLaterRounds() {
		addDaily("Alex", false);
		Instant next = time("next_at");

		post("Alex", "/api/reminders/" + bins + "/snooze", Map.of("minutes", 10)).expectStatus().isNoContent();

		assertThat(time("next_at")).isEqualTo(next);
		done("Alex", next);
		assertThat(time("due_at")).isEqualTo(next);
	}

	@Test
	void stoppingEndsARepeatingReminder() {
		addDaily("Alex", false);

		post("Alex", "/api/reminders/" + bins + "/stop", Map.of()).expectStatus().isNoContent();
		daysPass(2);
		reminders.sendDue();

		assertThat(queued()).isEmpty();
		browsers.get("Alex").get("/api/reminders").expectBody().json("[]");
	}

	@Test
	void nobodyElseCanStopAPrivateRepeatingReminder() {
		addDaily("Alex", true);

		post("Sam", "/api/reminders/" + bins + "/stop", Map.of()).expectStatus().isNotFound();
		post("Sam", "/api/reminders/" + bins + "/done", Map.of("seenNextAt", time("next_at").toString()))
				.expectStatus().isNotFound();
		browsers.get("Alex").get("/api/reminders").expectBody().jsonPath("$.length()").isEqualTo(1);
	}

	@Test
	void refusesInvalidRepeats() {
		String tomorrow = tomorrow().toString();
		refused(repeat(0, "DAYS", tomorrow, "UTC"));
		refused(repeat(1000, "DAYS", tomorrow, "UTC"));
		refused(repeat(1, "HOURS", tomorrow, "UTC"));
		refused(repeat(1, "DAYS", "soon", "UTC"));
		refused(repeat(1, "DAYS", tomorrow().plusYears(2).toString(), "UTC"));
		refused(repeat(1, "DAYS", tomorrow().minusYears(2).toString(), "UTC"));
		refused(repeat(1, "DAYS", tomorrow, "Nowhere/City"));
		refused(Map.of("every", 1, "unit", "DAYS", "startsAt", tomorrow));
		Map<String, Object> both = new HashMap<>(Map.of("id", bins, "title", "Bins", "isPrivate", false));
		both.put("inSeconds", 60);
		both.put("repeat", repeat(1, "DAYS", tomorrow, "UTC"));
		post("Alex", "/api/reminders", both).expectStatus().isBadRequest();
	}

	/** At this time tomorrow, and every day after. */
	private void addDaily(String person, boolean isPrivate) {
		post(person, "/api/reminders", Map.of("id", bins, "title", "Bins", "isPrivate", isPrivate, "repeat",
				repeat(1, "DAYS", tomorrow().toString(), "UTC"))).expectStatus().isNoContent();
	}

	private void refused(Map<String, Object> repeat) {
		post("Alex", "/api/reminders", Map.of("id", bins, "title", "Bins", "isPrivate", false, "repeat", repeat))
				.expectStatus().isBadRequest();
	}

	private static Map<String, Object> repeat(int every, String unit, String startsAt, String timeZone) {
		return Map.of("every", every, "unit", unit, "startsAt", startsAt, "timeZone", timeZone);
	}

	private static LocalDateTime tomorrow() {
		return LocalDateTime.now(ZoneOffset.UTC).plusDays(1).truncatedTo(ChronoUnit.SECONDS);
	}

	/** As if this many days, and an hour, had gone by since a daily one was added. */
	private void daysPass(int days) {
		String ago = "make_interval(hours => " + (days * 24 + 1) + ")";
		jdbc.sql("UPDATE reminder SET starts_at = starts_at - " + ago + ", due_at = due_at - " + ago
				+ ", next_at = next_at - " + ago).update();
	}

	private void done(String person, Instant seenNextAt) {
		post(person, "/api/reminders/" + bins + "/done", Map.of("seenNextAt", seenNextAt.toString())).expectStatus()
				.isNoContent();
	}

	private Instant time(String column) {
		return jdbc.sql("SELECT " + column + " FROM reminder")
				.query((row, number) -> row.getObject(1, OffsetDateTime.class).toInstant())
				.single();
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
