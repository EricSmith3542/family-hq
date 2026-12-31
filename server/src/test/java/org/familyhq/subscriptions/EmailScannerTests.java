package org.familyhq.subscriptions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.familyhq.TestPeople.ALEX;
import static org.familyhq.TestPeople.SAM;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import org.familyhq.TestDatabase;
import org.familyhq.TestPeople;
import org.familyhq.ai.AiAnswerException;
import org.familyhq.ai.AiModel;
import org.familyhq.ai.AiUnavailableException;
import org.familyhq.ai.AiUnavailableException.Reason;
import org.familyhq.email.Email;
import org.familyhq.subscriptions.EmailReader.Answer;
import org.familyhq.subscriptions.EmailReader.Item;
import org.familyhq.subscriptions.EmailReader.Status;
import org.familyhq.subscriptions.EmailScans.Problem;
import org.familyhq.subscriptions.EmailScans.Result;
import org.familyhq.subscriptions.ScanSchedule.Repeats;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Whole scans of the made-up emails, with a stand-in for the AI. */
@SpringBootTest(properties = { "family-hq.email.made-up=true", "family-hq.subscriptions.check-every=1h",
		"family-hq.subscriptions.max-emails-per-scan=8" })
@Import({ TestDatabase.class, TestPeople.class, EmailScannerTests.FakeAiConfiguration.class })
class EmailScannerTests {

	static class FakeAi implements AiModel {

		private final List<String> questions = new ArrayList<>();

		private Function<String, Answer> answer;

		@Override
		public boolean isSetUp() {
			return true;
		}

		@Override
		public <T> T read(String instructions, String text, Class<T> shape) {
			questions.add(text);
			return shape.cast(answer.apply(text));
		}

	}

	@TestConfiguration(proxyBeanMethods = false)
	static class FakeAiConfiguration {

		@Bean
		@Primary
		FakeAi fakeAi() {
			return new FakeAi();
		}

	}

	@Autowired
	private FakeAi ai;

	@Autowired
	private EmailScanner scanner;

	@Autowired
	private EmailScans scans;

	@Autowired
	private Subscriptions subscriptions;

	@Autowired
	private JdbcClient jdbc;

	@BeforeEach
	void startAgain() {
		for (String table : List.of("subscription", "scanned_email", "email_scan", "device")) {
			jdbc.sql("DELETE FROM " + table).update();
		}
		signIn(ALEX);
		ai.questions.clear();
		ai.answer = question -> question.contains("From: billing@streamly.example")
				? new Answer(List.of(new Item("Streamly", Status.ACTIVE, Optional.of(15.99), Optional.of("USD"),
						Optional.of(Frequency.MONTHLY), Optional.empty(), Optional.empty(), 1)))
				: new Answer(List.of());
	}

	@Test
	void addsWhatItFindsForThePersonWhoseEmailItIs() {
		Result result = scanFor(ALEX);

		assertThat(result.found()).isEqualTo(1);
		assertThat(result.problem()).isNull();
		assertThat(jdbc.sql("SELECT name || ' ' || cost || ' ' || currency || ' ' || frequency || ' ' || (private_to = owner_id) "
				+ "FROM subscription WHERE owner_id = ?").param(ALEX).query(String.class).list())
				.containsExactly("Streamly 15.99 USD MONTHLY true");
	}

	@Test
	void neverMixesSendersOrSendsAnEmailTwice() {
		scanFor(ALEX);
		scanFor(ALEX);
		List<String> emails = ai.questions.stream().flatMap(text -> text.lines())
				.filter(line -> line.startsWith("Subject: ") || line.startsWith("Received: ")).toList();
		int questions = ai.questions.size();
		scanFor(ALEX);

		assertThat(ai.questions).hasSize(questions).allSatisfy(question -> assertThat(
				question.lines().filter(line -> line.startsWith("From: ")).distinct()).hasSize(1));
		// Two lines for each of the 11 made-up emails.
		assertThat(emails).hasSize(22);
	}

	@Test
	void stopsAtTheLimitAndCarriesOnNextTime() {
		Result first = scanFor(ALEX);
		Result second = scanFor(ALEX);

		assertThat(first.emailsRead()).isEqualTo(8);
		assertThat(first.moreWaiting()).isTrue();
		assertThat(second.emailsRead()).isEqualTo(3);
		assertThat(second.moreWaiting()).isFalse();
	}

	@Test
	void anOutageKeepsWhatWasDoneAndTriesTheRestLater() {
		Function<String, Answer> working = ai.answer;
		ai.answer = question -> {
			if (ai.questions.size() > 1) {
				throw new AiUnavailableException(Reason.LIMIT_REACHED, null);
			}
			return working.apply(question);
		};
		Result stopped = scanFor(ALEX);
		assertThat(stopped.problem()).isEqualTo(Problem.AI_LIMIT_REACHED);
		assertThat(stopped.emailsRead()).isPositive();

		ai.answer = working;
		scanFor(ALEX);
		scanFor(ALEX);
		assertThat(jdbc.sql("SELECT count(*) FROM scanned_email").query(Integer.class).single()).isEqualTo(11);
	}

	@Test
	void anEmailTheAiCannotReadDoesNotBlockTheOthers() {
		Function<String, Answer> working = ai.answer;
		ai.answer = question -> {
			if (question.contains("From: support@totally-real-billing.example")) {
				throw new AiAnswerException("refused");
			}
			return working.apply(question);
		};

		Result result = scanFor(ALEX);

		assertThat(result.problem()).isNull();
		assertThat(result.skipped()).isEqualTo(1);
		assertThat(result.found()).isEqualTo(1);
	}

	@Test
	void aBugDoesNotLeaveTheScanRunningForever() {
		ai.answer = question -> {
			throw new IllegalStateException("bug");
		};

		assertThat(scanFor(ALEX).problem()).isEqualTo(Problem.UNEXPECTED);
		assertThat(scans.state(ALEX).running()).isFalse();
	}

	@Test
	void aMissedScanHappensOnceAndTheNextIsPlanned() {
		scans.setSchedule(ALEX, new ScanSchedule(Repeats.DAILY, 1, LocalTime.of(7, 0), ZoneId.of("UTC")));
		assertThat(scans.startDue()).isEmpty();
		jdbc.sql("UPDATE email_scan SET next_scan_at = now() - interval '5 days'").update();

		assertThat(scans.startDue()).contains(ALEX);
		assertThat(scans.startDue()).isEmpty();
		assertThat(scans.state(ALEX).running()).isTrue();
		assertThat(scans.state(ALEX).nextScanAt()).isBetween(Instant.now(), Instant.now().plus(Duration.ofDays(1)));
	}

	@Test
	void nothingIsScannedForSomeoneSignedOutEverywhereUntilTheySignIn() {
		scans.setSchedule(ALEX, new ScanSchedule(Repeats.DAILY, 1, LocalTime.of(7, 0), ZoneId.of("UTC")));
		jdbc.sql("UPDATE email_scan SET next_scan_at = now() - interval '5 days'").update();
		jdbc.sql("DELETE FROM device").update();
		signIn(SAM);

		assertThat(scans.startDue()).isEmpty();

		signIn(ALEX);
		assertThat(scans.startDue()).contains(ALEX);
		assertThat(scans.state(ALEX).schedule().repeats()).isEqualTo(Repeats.DAILY);
	}

	@Test
	void scanningNowDoesNotStartTwoScansOrTurnTheScheduleOn() {
		scans.scanSoon(ALEX);
		assertThat(scans.startDue()).contains(ALEX);
		scans.scanSoon(ALEX);

		assertThat(scans.startDue()).isEmpty();
		assertThat(scans.state(ALEX).nextScanAt()).isNull();
	}

	@Test
	void aScanCutOffByARestartIsReportedAndCanRunAgain() {
		scans.scanSoon(ALEX);
		scans.startDue();

		EmailScans afterRestart = new EmailScans(jdbc);

		assertThat(afterRestart.state(ALEX).running()).isFalse();
		assertThat(afterRestart.state(ALEX).lastResult().problem()).isEqualTo(Problem.INTERRUPTED);
	}

	@Test
	void eachPersonHasTheirOwnScan() {
		scans.setSchedule(ALEX, new ScanSchedule(Repeats.WEEKLY, 5, LocalTime.of(21, 30), ZoneId.of("Asia/Tokyo")));

		assertThat(scans.state(ALEX).schedule())
				.isEqualTo(new ScanSchedule(Repeats.WEEKLY, 5, LocalTime.of(21, 30), ZoneId.of("Asia/Tokyo")));
		assertThat(scans.state(SAM).schedule().repeats()).isEqualTo(Repeats.OFF);
	}

	@Test
	void aNewPriceReplacesTheOldOneAndNeedsCheckingAgain() {
		learn("Streamly", "13.99", true, 30);
		confirm();
		learn("streamly", "15.99", true, 1);

		assertThat(only()).isEqualTo("Streamly 15.99 active unconfirmed");
	}

	@Test
	void theSameDetailsAgainStayConfirmed() {
		learn("Streamly", "13.99", true, 30);
		confirm();
		learn("Streamly", "13.99", true, 1);

		assertThat(only()).isEqualTo("Streamly 13.99 active confirmed");
	}

	@Test
	void olderEmailsOnlyFillGaps() {
		learn("Streamly", null, false, 1);
		learn("Streamly", "13.99", true, 30);
		learn("Streamly", "9.99", true, 60);

		assertThat(only()).isEqualTo("Streamly 13.99 ended unconfirmed");
	}

	@Test
	void anotherCompanyCannotCancelOrChangeASubscription() {
		learnFrom("billing@mail.streamly.co.uk", "Streamly", "13.99", true, 30);
		learnFrom("support@scam.co.uk", "Streamly", "999.99", false, 2);
		assertThat(only()).isEqualTo("Streamly 13.99 active unconfirmed");

		learnFrom("no-reply@account.streamly.co.uk", "Streamly", "15.99", true, 1);
		assertThat(only()).isEqualTo("Streamly 15.99 active unconfirmed");
	}

	@Test
	void aRemovedSubscriptionIsNotFoundAgain() {
		learn("Streamly", "13.99", true, 30);
		subscriptions.remove(id(), version(), ALEX);
		learn("Streamly", "15.99", true, 1);

		assertThat(jdbc.sql("SELECT count(*) FROM subscription WHERE removed_at IS NOT NULL").query(Integer.class)
				.single()).isEqualTo(1);
		assertThat(only()).startsWith("Streamly 15.99");
	}

	private void signIn(UUID memberId) {
		jdbc.sql("INSERT INTO device (id, member_id, name, key_hash) VALUES (?, ?, 'Phone', ?)")
				.params(UUID.randomUUID(), memberId, memberId.toString().getBytes(StandardCharsets.UTF_8)).update();
	}

	private Result scanFor(UUID memberId) {
		scans.scanSoon(memberId);
		scanner.scanDue();
		return scans.state(memberId).lastResult();
	}

	private void learn(String name, String cost, boolean active, int daysAgo) {
		learnFrom("billing@streamly.example", name, cost, active, daysAgo);
	}

	private void learnFrom(String sender, String name, String cost, boolean active, int daysAgo) {
		Instant receivedAt = Instant.now().minus(Duration.ofDays(daysAgo));
		subscriptions.save(ALEX, List.<Email>of(),
				List.of(new Finding(name, cost == null ? null : new BigDecimal(cost),
						cost == null ? null : "USD", null, null, false, active, sender, receivedAt)));
	}

	private void confirm() {
		subscriptions.confirm(id(), version(), ALEX);
	}

	private UUID id() {
		return jdbc.sql("SELECT id FROM subscription").query(UUID.class).single();
	}

	private int version() {
		return jdbc.sql("SELECT version FROM subscription").query(Integer.class).single();
	}

	private String only() {
		return jdbc.sql("""
				SELECT concat_ws(' ', name, cost, CASE WHEN active THEN 'active' ELSE 'ended' END,
					CASE WHEN confirmed_at IS NULL THEN 'unconfirmed' ELSE 'confirmed' END) FROM subscription
				""").query(String.class).single();
	}

}
