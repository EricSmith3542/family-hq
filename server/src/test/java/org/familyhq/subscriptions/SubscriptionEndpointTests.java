package org.familyhq.subscriptions;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import org.familyhq.TestDatabase;
import org.familyhq.TestPeople;
import org.familyhq.reminders.Reminders;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;

/** Uses the same requests as the web app. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "family-hq.push.check-every=1h", "family-hq.reminders.check-every=1h",
				"family-hq.subscriptions.check-every=1h" })
@Import({ TestDatabase.class, TestPeople.class })
class SubscriptionEndpointTests {

	private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

	private static final String DEVICE_KEY = "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4";

	@LocalServerPort
	private int port;

	@Autowired
	private Subscriptions subscriptions;

	@Autowired
	private Reminders reminders;

	@Autowired
	private TransactionTemplate transaction;

	@Autowired
	private JdbcClient jdbc;

	private RestTestClient client;

	private TestPeople.Browser alex;

	private TestPeople.Browser sam;

	private final UUID netflix = UUID.randomUUID();

	@BeforeEach
	void setUp() {
		client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
		jdbc.sql("DELETE FROM push_subscription").update();
		jdbc.sql("DELETE FROM reminder").update();
		jdbc.sql("DELETE FROM subscription").update();
		alex = TestPeople.Browser.signIn(client, "Alex");
		sam = TestPeople.Browser.signIn(client, "Sam");
	}

	@Test
	void everyoneSeesASharedSubscription() {
		LocalDate lastMonth = TODAY.minusDays(3);
		add(alex, details(Map.of("renewalDate", lastMonth)));
		add(alex, details(Map.of("renewalDate", lastMonth))); // Sent twice, such as after a lost answer.

		sam.get("/api/subscriptions").expectStatus().isOk().expectBody()
				.jsonPath("$.currency").isEqualTo("USD")
				.jsonPath("$.subscriptions.length()").isEqualTo(1)
				.jsonPath("$.subscriptions[0].name").isEqualTo("Netflix")
				.jsonPath("$.subscriptions[0].cost").isEqualTo(15.99)
				.jsonPath("$.subscriptions[0].frequency").isEqualTo("MONTHLY")
				.jsonPath("$.subscriptions[0].renewalDate").isEqualTo(lastMonth.toString())
				.jsonPath("$.subscriptions[0].nextRenewal").isEqualTo(lastMonth.plusMonths(1).toString())
				.jsonPath("$.subscriptions[0].addedBy").isEqualTo("Alex");
	}

	@Test
	void sendingTheSameDetailsAgainHasNoEffect() {
		// The renewal has passed, so the next one is no longer the date that was entered.
		Map<String, Object> details = details(Map.of("cost", 5, "renewalDate", TODAY.minusDays(3), "remindDaysBefore", 5));
		add(alex, details);
		details.putAll(Map.of("cost", new BigDecimal("5.00"), "name", " Netflix "));
		add(alex, details);

		assertThat(names(alex)).containsExactly("Netflix");
		assertThat(waiting()).hasSize(1);
	}

	@Test
	void refusesToAddItAgainWithOtherDetails() {
		add(alex, details(Map.of("remindDaysBefore", 5)));
		for (Map<String, ?> change : List.of(Map.of("cost", 16.99), Map.of("name", "Hulu"),
				Map.of("frequency", "YEARLY"), Map.of("renewalDate", TODAY.plusDays(21)),
				Map.of("remindDaysBefore", 6), Map.of("timeZone", "Asia/Tokyo"), Map.of("isPrivate", true))) {
			Map<String, Object> changed = details(Map.of("remindDaysBefore", 5));
			changed.putAll(change);
			tryToAdd(alex, changed).expectStatus().isEqualTo(409).expectBody().jsonPath("$.details").doesNotExist();
		}
		tryToAdd(alex, details(Map.of())).expectStatus().isEqualTo(409);

		alex.get("/api/subscriptions").expectBody()
				.jsonPath("$.subscriptions.length()").isEqualTo(1)
				.jsonPath("$.subscriptions[0].cost").isEqualTo(15.99)
				.jsonPath("$.subscriptions[0].isPrivate").isEqualTo(false)
				.jsonPath("$.subscriptions[0].version").isEqualTo(1);
	}

	@Test
	void addingAPrivateOneAgainAsSharedDoesNotShareIt() {
		add(alex, details(Map.of("isPrivate", true)));
		tryToAdd(alex, details(Map.of())).expectStatus().isEqualTo(409);
		assertThat(names(sam)).isEmpty();
	}

	@Test
	void refusesToAddItAgainOnceItIsCancelled() {
		add(alex, details(Map.of()));
		cancel(sam, 1).expectStatus().isNoContent();
		tryToAdd(alex, details(Map.of())).expectStatus().isEqualTo(409);
		assertThat(names(alex)).isEmpty();
	}

	@Test
	void usingTheIdOfAnotherPersonsSubscriptionRevealsNothing() {
		add(alex, details(Map.of("isPrivate", true)));
		// The same answer as for an id that nobody uses, whether or not the details match.
		for (Map<String, ?> change : List.<Map<String, ?>>of(Map.of(), Map.of("isPrivate", true), Map.of("cost", 1))) {
			tryToAdd(sam, details(change)).expectStatus().isNoContent().expectBody().isEmpty();
		}
		assertThat(names(sam)).isEmpty();
		alex.get("/api/subscriptions").expectBody().jsonPath("$.subscriptions[0].cost").isEqualTo(15.99);
	}

	@Test
	void nobodyCanSeeOrChangeAnotherPersonsPrivateSubscription() {
		add(alex, details(Map.of("isPrivate", true, "remindDaysBefore", 3)));

		assertThat(names(sam)).isEmpty();
		sam.get("/api/reminders").expectBody().json("[]");
		edit(sam, 1, details(Map.of())).expectStatus().isNotFound();
		cancel(sam, 1).expectStatus().isNotFound();
		assertThat(names(alex)).containsExactly("Netflix");
	}

	@Test
	void aPrivateSubscriptionCanBeSharedButNotTheOtherWayRound() {
		add(alex, details(Map.of("isPrivate", true, "remindDaysBefore", 3)));
		edit(alex, 1, details(Map.of("remindDaysBefore", 3))).expectStatus().isNoContent();
		assertThat(names(sam)).containsExactly("Netflix");
		sam.get("/api/reminders").expectBody().jsonPath("$.length()").isEqualTo(1);

		edit(sam, 2, details(Map.of("isPrivate", true))).expectStatus().isNoContent();
		assertThat(names(alex)).containsExactly("Netflix");
		assertThat(names(sam)).containsExactly("Netflix");
	}

	@Test
	void neverGuessesWhetherItIsPrivate() {
		Map<String, Object> missing = details(Map.of());
		missing.remove("isPrivate");
		Map<String, Object> empty = details(Map.of());
		empty.put("isPrivate", null);

		tryToAdd(alex, missing).expectStatus().isBadRequest();
		tryToAdd(alex, empty).expectStatus().isBadRequest();
		assertThat(names(alex)).isEmpty();

		add(alex, details(Map.of("isPrivate", true)));
		edit(alex, 1, missing).expectStatus().isBadRequest();
		edit(alex, 1, empty).expectStatus().isBadRequest();
		assertThat(names(alex)).containsExactly("Netflix");
		assertThat(names(sam)).isEmpty();
	}

	@Test
	void onlyItsOwnerIsEverRemindedOfAPrivateSubscription() {
		turnOnNotifications(alex, "alex");
		turnOnNotifications(sam, "sam");
		add(alex, details(Map.of("isPrivate", true, "remindDaysBefore", 5)));
		onlyAlexIsReminded();

		Map<String, Object> renamed = details(Map.of("name", "Hulu", "isPrivate", true, "remindDaysBefore", 5));
		edit(alex, 1, renamed).expectStatus().isNoContent();
		onlyAlexIsReminded();

		jdbc.sql("UPDATE subscription SET reminded_renewal = ?").param(TODAY.minusDays(1)).update();
		subscriptions.planNextReminders();
		onlyAlexIsReminded();

		cancel(alex, 2).expectStatus().isNoContent();
		assertThat(waiting()).isEmpty();
		edit(alex, 2, renamed).expectStatus().isNoContent();
		onlyAlexIsReminded();
	}

	@Test
	void nobodyCanRestoreAnotherPersonsPrivateSubscription() {
		add(alex, details(Map.of("isPrivate", true, "remindDaysBefore", 5)));
		cancel(alex, 1).expectStatus().isNoContent();

		edit(sam, 1, details(Map.of())).expectStatus().isNotFound();
		edit(sam, 2, details(Map.of())).expectStatus().isNotFound();
		tryToAdd(sam, details(Map.of())).expectStatus().isNoContent();
		assertThat(names(alex)).isEmpty();
		assertThat(names(sam)).isEmpty();
		assertThat(waiting()).isEmpty();
	}

	@Test
	void refusesDevicesThatAreSignedOut() {
		add(alex, details(Map.of()));
		sam.post("/api/devices/" + alex.deviceId + "/sign-out", Map.of("password", TestPeople.PASSWORD))
				.expectStatus().isNoContent();

		alex.get("/api/subscriptions").expectStatus().isUnauthorized();
		tryToAdd(alex, details(Map.of())).expectStatus().isUnauthorized();
		edit(alex, 1, details(Map.of())).expectStatus().isUnauthorized();
		cancel(alex, 1).expectStatus().isUnauthorized();

		// The same without any sign-in at all.
		client.get().uri("/api/subscriptions").exchange().expectStatus().isUnauthorized();
		for (String path : List.of("", "/" + netflix, "/" + netflix + "/cancel")) {
			client.post().uri("/api/subscriptions" + path).contentType(MediaType.APPLICATION_JSON).body(Map.of())
					.exchange().expectStatus().isUnauthorized();
		}
		assertThat(names(sam)).containsExactly("Netflix");
	}

	@Test
	void remindsTheChosenNumberOfDaysBefore() {
		add(alex, details(Map.of("renewalDate", TODAY.plusDays(20), "remindDaysBefore", 5)));

		assertThat(waiting()).singleElement().asString().startsWith("Netflix renews on ");
		assertThat(dueAt()).isEqualTo(TODAY.plusDays(15) + " 09:00");
		alex.get("/api/reminders").expectBody().jsonPath("$[0].isForSubscription").isEqualTo(true);
	}

	@Test
	void changingWhatTheReminderSaysReplacesIt() {
		add(alex, details(Map.of("remindDaysBefore", 5)));
		edit(alex, 1, details(Map.of("remindDaysBefore", 2))).expectStatus().isNoContent();
		assertThat(waiting()).hasSize(1);
		assertThat(dueAt()).isEqualTo(TODAY.plusDays(18) + " 09:00");

		edit(alex, 2, details(Map.of())).expectStatus().isNoContent();
		assertThat(waiting()).isEmpty();
	}

	@Test
	void changingOnlyTheCostDoesNotRepeatAFinishedReminder() {
		add(alex, details(Map.of("remindDaysBefore", 5)));
		jdbc.sql("UPDATE reminder SET done_at = now()").update();

		edit(alex, 1, details(Map.of("remindDaysBefore", 5, "cost", 17.99))).expectStatus().isNoContent();
		assertThat(waiting()).isEmpty();
	}

	@Test
	void plansTheNextReminderOnceTheRenewalHasPassed() {
		add(alex, details(Map.of("remindDaysBefore", 5)));
		jdbc.sql("UPDATE reminder SET notified_at = now(), title = 'Old'").update();
		subscriptions.planNextReminders();
		assertThat(waiting()).containsExactly("Old");

		jdbc.sql("UPDATE subscription SET reminded_renewal = ?").param(TODAY.minusDays(1)).update();
		subscriptions.planNextReminders();
		subscriptions.planNextReminders();
		assertThat(waiting()).singleElement().asString().startsWith("Netflix renews on ");
	}

	@Test
	void oneThatFailsDoesNotStopTheOthers() {
		UUID unreadable = addDue("Unreadable");
		UUID healthy = addDue("Healthy");
		UUID unplannable = addDue("Unplannable");
		UUID alsoHealthy = addDue("Also healthy");
		jdbc.sql("UPDATE subscription SET time_zone = 'Mars/Base' WHERE id = ?").param(unreadable).update();
		// Later than the database allows for a reminder, so it fails after finishing the old one.
		jdbc.sql("UPDATE subscription SET renewal_date = '300000-01-01' WHERE id = ?").param(unplannable).update();

		subscriptions.planNextReminders();

		assertThat(titlesAbout(healthy)).singleElement().asString().startsWith("Healthy renews on ");
		assertThat(titlesAbout(alsoHealthy)).singleElement().asString().startsWith("Also healthy renews on ");
		assertThat(titlesAbout(unreadable)).containsExactly("Old");
		// Each has its own transaction, so its old reminder was not finished either.
		assertThat(titlesAbout(unplannable)).containsExactly("Old");
		assertThat(names(alex)).containsExactly("Also healthy", "Healthy", "Unplannable");
	}

	@Test
	void doesNotPlanAReminderForOneThatIsBeingCancelled() throws Exception {
		UUID id = addDue("Netflix");
		CompletableFuture<Void> planning = transaction.execute(status -> {
			jdbc.sql("UPDATE subscription SET cancelled_at = now() WHERE id = ?").param(id).update();
			reminders.finishAbout(id);
			CompletableFuture<Void> started = CompletableFuture.runAsync(subscriptions::planNextReminders);
			awaitSomeoneWaitingForALock();
			return started;
		});
		planning.get(10, TimeUnit.SECONDS);
		assertThat(waiting()).isEmpty();
	}

	@Test
	void leavesASnoozedReminderAlone() {
		add(alex, details(Map.of("remindDaysBefore", 5)));
		jdbc.sql("UPDATE reminder SET title = 'Snoozed'").update();
		jdbc.sql("UPDATE subscription SET reminded_renewal = ?").param(TODAY.minusDays(1)).update();
		subscriptions.planNextReminders();
		assertThat(waiting()).hasSize(2).contains("Snoozed");

		cancel(alex, 1).expectStatus().isNoContent();
		assertThat(waiting()).isEmpty();
	}

	@Test
	void cancellingRemovesItAndItsReminder() {
		add(alex, details(Map.of("remindDaysBefore", 5)));
		cancel(sam, 1).expectStatus().isNoContent();
		cancel(sam, 1).expectStatus().isNoContent();

		assertThat(names(alex)).isEmpty();
		assertThat(waiting()).isEmpty();
		subscriptions.planNextReminders();
		assertThat(waiting()).isEmpty();
	}

	@Test
	void refusesToChangeOrCancelWhatSomeoneElseJustEdited() {
		add(alex, details(Map.of()));
		edit(sam, 1, details(Map.of("name", "Netflix Premium"))).expectStatus().isNoContent();

		edit(alex, 1, details(Map.of("cost", 1))).expectStatus().isEqualTo(409);
		cancel(alex, 1).expectStatus().isEqualTo(409);
		assertThat(names(alex)).containsExactly("Netflix Premium");
	}

	@Test
	void anEditByWhoeverHadNotSeenTheCancellationBringsItBack() {
		add(alex, details(Map.of("remindDaysBefore", 5)));
		cancel(alex, 1).expectStatus().isNoContent();

		edit(sam, 1, details(Map.of("remindDaysBefore", 5, "cost", 17.99))).expectStatus().isNoContent();
		assertThat(names(alex)).containsExactly("Netflix");
		assertThat(waiting()).hasSize(1);
	}

	@Test
	void refusesDetailsThatMakeNoSense() {
		for (Map<String, ?> wrong : List.of(Map.of("name", " "), Map.of("name", "x".repeat(101)), Map.of("cost", -1),
				Map.of("cost", 1.999), Map.of("frequency", "HOURLY"), Map.of("renewalDate", "0020-01-01"),
				Map.of("remindDaysBefore", -1), Map.of("remindDaysBefore", 366), Map.of("timeZone", "Mars/Base"))) {
			alex.post("/api/subscriptions", Map.of("id", netflix, "details", details(wrong)))
					.expectStatus().isBadRequest();
		}
		assertThat(names(alex)).isEmpty();
	}

	/** Refused without writing the number out in full, which would need gigabytes. */
	@ParameterizedTest
	@ValueSource(strings = { "1E2147483647", "9E2147483647", "1E-2147483647", "-1E2147483647", "1E8", "100000000",
			"99999999.991" })
	void refusesExtremeCosts(BigDecimal cost) {
		tryToAdd(alex, details(Map.of("cost", cost))).expectStatus().isBadRequest();
		add(alex, details(Map.of()));
		edit(alex, 1, details(Map.of("cost", cost))).expectStatus().isBadRequest();
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "0E2147483647", "99999999.99" })
	void allowsTheLowestAndHighestCost(BigDecimal cost) {
		add(alex, details(Map.of("cost", cost)));
		assertThat(jdbc.sql("SELECT cost FROM subscription").query(BigDecimal.class).single())
				.isEqualByComparingTo(cost);
	}

	private static Map<String, Object> details(Map<String, ?> changes) {
		Map<String, Object> details = new HashMap<>(Map.of("name", "Netflix", "cost", 15.99, "frequency", "MONTHLY",
				"renewalDate", TODAY.plusDays(20), "isPrivate", false, "timeZone", "UTC"));
		details.putAll(changes);
		return details;
	}

	private void add(TestPeople.Browser person, Map<String, ?> details) {
		tryToAdd(person, details).expectStatus().isNoContent();
	}

	private RestTestClient.ResponseSpec tryToAdd(TestPeople.Browser person, Map<String, ?> details) {
		return person.post("/api/subscriptions", Map.of("id", netflix, "details", details));
	}

	/** One whose renewal has passed, and whose reminder was sent. */
	private UUID addDue(String name) {
		UUID id = UUID.randomUUID();
		alex.post("/api/subscriptions", Map.of("id", id, "details", details(Map.of("name", name, "remindDaysBefore", 5))))
				.expectStatus().isNoContent();
		jdbc.sql("UPDATE reminder SET notified_at = now(), title = 'Old' WHERE about = ?").param(id).update();
		jdbc.sql("UPDATE subscription SET reminded_renewal = ? WHERE id = ?").params(TODAY.minusDays(1), id).update();
		return id;
	}

	private void awaitSomeoneWaitingForALock() {
		for (int tries = 0; tries < 100; tries++) {
			if (jdbc.sql("SELECT count(*) FROM pg_locks WHERE NOT granted").query(Integer.class).single() > 0) {
				return;
			}
			LockSupport.parkNanos(Duration.ofMillis(50).toNanos());
		}
		throw new AssertionError("Nobody waited");
	}

	private static void turnOnNotifications(TestPeople.Browser person, String device) {
		person.post("/api/notifications/turn-on", Map.of("endpoint", "https://fcm.googleapis.com/fcm/send/" + device,
				"keys", Map.of("p256dh", DEVICE_KEY, "auth", "BTBZMqHH6r4Tts7J_aSIgg"))).expectStatus().isNoContent();
	}

	/** Sends the one reminder that is waiting, and checks who can see it and who is notified. */
	private void onlyAlexIsReminded() {
		alex.get("/api/reminders").expectBody().jsonPath("$.length()").isEqualTo(1);
		sam.get("/api/reminders").expectBody().json("[]");
		jdbc.sql("DELETE FROM push_message").update();
		jdbc.sql("UPDATE reminder SET due_at = now() WHERE done_at IS NULL").update();
		reminders.sendDue();
		assertThat(jdbc.sql("SELECT endpoint FROM push_message m JOIN push_subscription s ON s.id = subscription_id")
				.query(String.class).list()).containsExactly("https://fcm.googleapis.com/fcm/send/alex");
	}

	private RestTestClient.ResponseSpec edit(TestPeople.Browser person, int version, Map<String, ?> details) {
		return person.post("/api/subscriptions/" + netflix, Map.of("version", version, "details", details));
	}

	private RestTestClient.ResponseSpec cancel(TestPeople.Browser person, int version) {
		return person.post("/api/subscriptions/" + netflix + "/cancel", Map.of("version", version));
	}

	private static List<String> names(TestPeople.Browser person) {
		var body = person.get("/api/subscriptions").expectStatus().isOk()
				.expectBody(SubscriptionsController.Overview.class).returnResult().getResponseBody();
		return body.subscriptions().stream().map(SubscriptionsController.Listed::name).toList();
	}

	/** The titles of the reminders that are not finished. */
	private List<String> waiting() {
		return jdbc.sql("SELECT title FROM reminder WHERE done_at IS NULL").query(String.class).list();
	}

	private List<String> titlesAbout(UUID id) {
		return jdbc.sql("SELECT title FROM reminder WHERE about = ? AND done_at IS NULL").param(id)
				.query(String.class).list();
	}

	private String dueAt() {
		return jdbc.sql("SELECT to_char(due_at AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI') FROM reminder "
				+ "WHERE done_at IS NULL").query(String.class).single();
	}

}
