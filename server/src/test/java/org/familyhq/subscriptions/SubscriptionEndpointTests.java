package org.familyhq.subscriptions;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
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

/** Uses the same requests as the web app. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "family-hq.push.check-every=1h", "family-hq.reminders.check-every=1h",
				"family-hq.subscriptions.check-every=1h" })
@Import({ TestDatabase.class, TestPeople.class })
class SubscriptionEndpointTests {

	private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

	@LocalServerPort
	private int port;

	@Autowired
	private Subscriptions subscriptions;

	@Autowired
	private JdbcClient jdbc;

	private TestPeople.Browser alex;

	private TestPeople.Browser sam;

	private final UUID netflix = UUID.randomUUID();

	@BeforeEach
	void setUp() {
		RestTestClient client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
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

	private static Map<String, Object> details(Map<String, ?> changes) {
		Map<String, Object> details = new HashMap<>(Map.of("name", "Netflix", "cost", 15.99, "frequency", "MONTHLY",
				"renewalDate", TODAY.plusDays(20), "isPrivate", false, "timeZone", "UTC"));
		details.putAll(changes);
		return details;
	}

	private void add(TestPeople.Browser person, Map<String, ?> details) {
		person.post("/api/subscriptions", Map.of("id", netflix, "details", details)).expectStatus().isNoContent();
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

	private String dueAt() {
		return jdbc.sql("SELECT to_char(due_at AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI') FROM reminder "
				+ "WHERE done_at IS NULL").query(String.class).single();
	}

}
