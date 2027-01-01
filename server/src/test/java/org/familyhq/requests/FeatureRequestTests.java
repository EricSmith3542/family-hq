package org.familyhq.requests;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.familyhq.TestDatabase;
import org.familyhq.TestPeople;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Uses the same requests as the web app, and a made-up GitHub. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "family-hq.push.check-every=1h", "family-hq.reminders.check-every=1h",
				"family-hq.subscriptions.check-every=1h", "family-hq.requests.check-every=1h",
				"family-hq.requests.token=made-up-token", "family-hq.requests.repository=example/app" })
@Import({ TestDatabase.class, TestPeople.class })
class FeatureRequestTests {

	private static final String PULL_REQUEST = "https://github.com/example/app/pull/7";

	private static final String QUESTIONS = """
			{"outcome":"questions","title":"Add meals","plan":"The plan","questions":[
			{"question":"Which meals?","assumption":"Dinner"}]}""";

	private static final FakeGitHub github = new FakeGitHub();

	@LocalServerPort
	private int port;

	@Autowired
	private FeatureRequests requests;

	@Autowired
	private JdbcClient jdbc;

	private TestPeople.Browser alex;

	private TestPeople.Browser sam;

	private final UUID id = UUID.randomUUID();

	@DynamicPropertySource
	static void useFakeGitHub(DynamicPropertyRegistry registry) {
		registry.add("family-hq.requests.github", github::address);
	}

	@AfterAll
	static void stop() {
		github.server.stop(0);
	}

	@BeforeEach
	void setUp() {
		RestTestClient client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
		jdbc.sql("DELETE FROM push_subscription").update();
		jdbc.sql("DELETE FROM feature_request").update();
		jdbc.sql("DELETE FROM feature_request_start").update();
		github.reset();
		alex = TestPeople.Browser.signIn(client, "Alex");
		sam = TestPeople.Browser.signIn(client, "Sam");
	}

	@Test
	void aRequestBecomesAPullRequestThatEveryoneSees() {
		turnOnNotifications(alex);
		add(false);
		add(false); // Sent twice, such as after a lost answer.
		requests.check();

		assertThat(github.started).hasSize(1);
		JsonNode sent = github.started.getFirst();
		assertThat(sent.path("ref").asString()).isEqualTo("main");
		assertThat(sent.path("inputs").path("conversation").asString()).isEqualTo("Please add meals");
		assertThat(sent.path("inputs").path("skip_questions").asBoolean()).isFalse();
		assertThat(sent.path("inputs").path("request_id").asString()).matches("[A-Za-z0-9-]{1,40}");
		requests.check();
		requests.check();
		assertThat(github.started).hasSize(1);
		assertThat(status()).isEqualTo("RUNNING");
		assertThat(messages()).isEmpty();

		github.finish("{\"outcome\":\"pull_request\",\"title\":\"Add meals\",\"plan\":\"The plan\",\"pullRequest\":\""
				+ PULL_REQUEST + "\"}");
		requests.check();
		sam.get("/api/requests").expectStatus().isOk().expectBody()
				.jsonPath("$.isSetUp").isEqualTo(true)
				.jsonPath("$.requests.length()").isEqualTo(1)
				.jsonPath("$.requests[0].status").isEqualTo("PULL_REQUEST")
				.jsonPath("$.requests[0].addedBy").isEqualTo("Alex")
				.jsonPath("$.requests[0].title").isEqualTo("Add meals")
				.jsonPath("$.requests[0].pullRequest").isEqualTo(PULL_REQUEST)
				.jsonPath("$.requests[0].runUrl").isEqualTo("https://github.com/example/app/actions/runs/1");
		assertThat(messages()).singleElement().asString().contains("ready to review", "/requests");
	}

	@Test
	void questionsAreAnsweredInANewRun() {
		turnOnNotifications(alex);
		add(false);
		runAndFinish(QUESTIONS);
		assertThat(messages()).singleElement().asString().contains("has questions");
		sam.get("/api/requests").expectBody()
				.jsonPath("$.requests[0].status").isEqualTo("QUESTIONS")
				.jsonPath("$.requests[0].rounds[0].number").isEqualTo(1)
				.jsonPath("$.requests[0].rounds[0].questions[0].question").isEqualTo("Which meals?")
				.jsonPath("$.requests[0].rounds[0].questions[0].assumption").isEqualTo("Dinner");

		answer(sam, 1, " Lunch too ", false).expectStatus().isNoContent();
		answer(alex, 1, "Too late", false).expectStatus().isEqualTo(409);
		requests.check();
		assertThat(github.started).hasSize(2);
		assertThat(key(0)).isNotEqualTo(key(1));
		assertThat(conversation(1)).startsWith("Please add meals").contains("Which meals?", "Dinner")
				.endsWith("They answered\n\nLunch too");
		assertThat(github.started.get(1).path("inputs").path("skip_questions").asBoolean()).isFalse();

		// Asked again. The first questions can no longer be answered.
		github.finish(QUESTIONS);
		requests.check();
		answer(sam, 1, "Old", false).expectStatus().isEqualTo(409);
		assertThat(status()).isEqualTo("QUESTIONS");
		answer(sam, 2, "", true).expectStatus().isNoContent();
		requests.check();
		assertThat(conversation(2)).contains("Lunch too").endsWith("Nothing. Use your assumptions.");
		assertThat(github.started.get(2).path("inputs").path("skip_questions").asBoolean()).isTrue();
	}

	@Test
	void questionsCanBeSkippedFromTheStart() {
		add(true);
		requests.check();
		assertThat(github.started.getFirst().path("inputs").path("skip_questions").asBoolean()).isTrue();
	}

	@Test
	void aFailedOneSaysWhyAndCanBeTriedAgain() {
		add(false);
		runAndFinish("{\"outcome\":\"failed\",\"reason\":\"daily_limit\",\"detail\":\"Try again after 9:00.\"}");
		alex.get("/api/requests").expectBody()
				.jsonPath("$.requests[0].status").isEqualTo("FAILED")
				.jsonPath("$.requests[0].failure").isEqualTo("daily_limit")
				.jsonPath("$.requests[0].failureDetail").isEqualTo("Try again after 9:00.");

		sam.post(path("retry"), Map.of()).expectStatus().isNoContent();
		sam.post(path("retry"), Map.of()).expectStatus().isEqualTo(409);
		requests.check();
		assertThat(github.started).hasSize(2);
		assertThat(status()).isEqualTo("RUNNING");
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "not json", "[]", "null", "{\"outcome\":\"questions\",\"questions\":[]}",
			"{\"outcome\":\"pull_request\",\"pullRequest\":\"https://example.com/pull/7\"}",
			"{\"outcome\":\"pull_request\",\"pullRequest\":\"javascript:alert(1)\"}" })
	void anUnusableResultCountsAsFailed(String result) {
		add(false);
		runAndFinish(result);
		assertThat(status()).isEqualTo("FAILED");
		assertThat(jdbc.sql("SELECT count(*) FROM feature_request WHERE pull_request IS NOT NULL").query(Long.class)
				.single()).isZero();
	}

	@Test
	void aRunWithoutAResultCountsAsFailed() {
		add(false);
		requests.check();
		github.finish(null);
		requests.check();
		assertThat(status()).isEqualTo("FAILED");
	}

	@Test
	void aRunWhoseStartWasNotConfirmedIsFoundInsteadOfStartedTwice() {
		add(false);
		github.loseTheAnswer = true;
		requests.check();
		assertThat(status()).isEqualTo("STARTING");
		github.loseTheAnswer = false;
		requests.check();
		assertThat(status()).isEqualTo("RUNNING");
		assertThat(github.started).hasSize(1);
	}

	@Test
	void triesAgainWhileGitHubIsDownButNotForever() {
		add(false);
		github.status = 503;
		requests.check();
		assertThat(status()).isEqualTo("STARTING");
		jdbc.sql("UPDATE feature_request SET start_attempts = ?").param(FeatureRequests.MAX_START_ATTEMPTS).update();
		requests.check();
		assertThat(failure()).isEqualTo("unreachable");
	}

	@ParameterizedTest
	@ValueSource(ints = { 401, 403, 404, 422 })
	void aRefusalSaysThatTheSetupIsWrong(int status) {
		add(false);
		github.status = status;
		requests.check();
		assertThat(failure()).isEqualTo("github");
	}

	@Test
	void aRunningOneSurvivesAnOutage() {
		add(false);
		requests.check();
		github.status = 502;
		requests.check();
		assertThat(status()).isEqualTo("RUNNING");
	}

	@Test
	void theTokenGoesOnlyToGitHub() {
		add(false);
		runAndFinish(QUESTIONS);
		assertThat(github.authorizations).isNotEmpty().containsOnly("Bearer made-up-token");
		assertThat(github.storageAuthorizations).containsExactly("none");
	}

	@Test
	void refusesEmptyAndEnormousText() {
		for (String text : List.of("", "  ", "a".repeat(4001), "a\0b")) {
			alex.post("/api/requests", Map.of("id", id, "request", text, "skipQuestions", false)).expectStatus().isBadRequest();
		}
		add(false);
		runAndFinish(QUESTIONS);
		answer(alex, 1, " ", false).expectStatus().isBadRequest();
		answer(alex, 1, "a".repeat(4001), true).expectStatus().isBadRequest();
		assertThat(status()).isEqualTo("QUESTIONS");
	}

	@Test
	void aLongConversationStillFitsAndThenStopsAskingQuestions() {
		String question = "{\"question\":\"%s\",\"assumption\":\"%s\"}".formatted("q".repeat(3000), "a".repeat(3000));
		String many = "{\"outcome\":\"questions\",\"questions\":[" + String.join(",", Collections.nCopies(9, question)) + "]}";
		alex.post("/api/requests", Map.of("id", id, "request", "r".repeat(4000), "skipQuestions", false))
				.expectStatus().isNoContent();
		for (int round = 1; round <= FeatureRequests.MAX_ROUNDS; round++) {
			runAndFinish(many);
			assertThat(github.started.getLast().path("inputs").path("skip_questions").asBoolean()).isFalse();
			answer(alex, round, "x".repeat(4000), false).expectStatus().isNoContent();
		}
		requests.check();
		assertThat(github.started.getLast().path("inputs").path("skip_questions").asBoolean()).isTrue();
		assertThat(conversation(FeatureRequests.MAX_ROUNDS)).hasSizeBetween(40_000, 65_000);
	}

	@Test
	void limitsHowManyStartInADay() {
		add(false);
		runAndFinish("{}");
		started(TestPeople.ALEX, FeatureRequests.MAX_STARTS_PER_PERSON - 1);
		alex.post(path("retry"), Map.of()).expectStatus().isEqualTo(429);
		assertThat(status()).isEqualTo("FAILED");
		sam.post(path("retry"), Map.of()).expectStatus().isNoContent();

		started(TestPeople.SAM, FeatureRequests.MAX_STARTS - FeatureRequests.MAX_STARTS_PER_PERSON - 1);
		jdbc.sql("UPDATE feature_request_start SET member_id = ?").param(TestPeople.ALEX).update();
		addMore().expectStatus().isEqualTo(429); // None are Sam's, but there are too many in total.
		assertThat(jdbc.sql("SELECT count(*) FROM feature_request").query(Long.class).single()).isEqualTo(1);

		jdbc.sql("UPDATE feature_request_start SET started_at = now() - interval '25 hours'").update();
		addMore().expectStatus().isNoContent();
	}

	private RestTestClient.ResponseSpec addMore() {
		return sam.post("/api/requests", Map.of("id", UUID.randomUUID(), "request", "More", "skipQuestions", false));
	}

	private void started(UUID memberId, int times) {
		jdbc.sql("INSERT INTO feature_request_start (member_id) SELECT ?::uuid FROM generate_series(1, ?)")
				.params(memberId, times).update();
	}

	@Test
	void needsSigningIn() {
		RestTestClient stranger = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
		stranger.get().uri("/api/requests").exchange().expectStatus().isUnauthorized();
	}

	private void add(boolean skipQuestions) {
		alex.post("/api/requests", Map.of("id", id, "request", " Please add meals ", "skipQuestions", skipQuestions))
				.expectStatus().isNoContent();
	}

	private RestTestClient.ResponseSpec answer(TestPeople.Browser browser, int round, String answer, boolean startNow) {
		return browser.post(path("answer"), Map.of("round", round, "answer", answer, "startNow", startNow));
	}

	private void runAndFinish(String result) {
		requests.check();
		github.finish(result);
		requests.check();
	}

	private String path(String action) {
		return "/api/requests/" + id + "/" + action;
	}

	private String status() {
		return jdbc.sql("SELECT status FROM feature_request").query(String.class).single();
	}

	private String failure() {
		return jdbc.sql("SELECT failure FROM feature_request").query(String.class).single();
	}

	private static String conversation(int run) {
		return github.started.get(run).path("inputs").path("conversation").asString();
	}

	private static String key(int run) {
		return github.started.get(run).path("inputs").path("request_id").asString();
	}

	private void turnOnNotifications(TestPeople.Browser browser) {
		jdbc.sql("""
				INSERT INTO push_subscription (id, member_id, endpoint, device_key, auth, device_id)
				VALUES (gen_random_uuid(), ?, 'https://fcm.googleapis.com/fcm/send/requests', '', '', ?)
				""").params(TestPeople.ALEX, browser.deviceId).update();
	}

	private List<String> messages() {
		return jdbc.sql("SELECT content FROM push_message").query(String.class).list();
	}

	/** Behaves like GitHub for the few addresses that the app uses. */
	private static class FakeGitHub {

		final HttpServer server;

		final List<JsonNode> started = new ArrayList<>();

		final List<String> authorizations = new ArrayList<>();

		final List<String> storageAuthorizations = new ArrayList<>();

		final Map<Integer, String> results = new HashMap<>();

		int finished;

		/** What it answers to everything, or 0 for the usual. */
		int status;

		/** Starts the run, but answers as if it did not. */
		boolean loseTheAnswer;

		FakeGitHub() {
			try {
				server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			}
			catch (IOException ex) {
				throw new IllegalStateException(ex);
			}
			server.createContext("/repos/example/app/actions/", this::answer);
			server.createContext("/storage/", exchange -> {
				storageAuthorizations.add(authorization(exchange));
				reply(exchange, 200, zip(results.get(finished)));
			});
			server.start();
		}

		String address() {
			return "http://127.0.0.1:" + server.getAddress().getPort();
		}

		void reset() {
			started.clear();
			authorizations.clear();
			storageAuthorizations.clear();
			results.clear();
			finished = 0;
			status = 0;
			loseTheAnswer = false;
		}

		/** Finishes the latest run. Without a result, it left no file. */
		void finish(String result) {
			finished = started.size();
			results.put(finished, result);
		}

		private void answer(HttpExchange exchange) throws IOException {
			authorizations.add(authorization(exchange));
			String path = exchange.getRequestURI().getPath().substring("/repos/example/app/actions/".length());
			byte[] body = exchange.getRequestBody().readAllBytes();
			if (status != 0) {
				reply(exchange, status, new byte[0]);
			}
			else if (path.equals("workflows/feature-request.yml/dispatches")) {
				started.add(JsonMapper.shared().readTree(body));
				reply(exchange, loseTheAnswer ? 500 : 200, "{\"workflow_run_id\":%d}".formatted(started.size()));
			}
			else if (path.equals("workflows/feature-request.yml/runs")) {
				List<String> runs = new ArrayList<>();
				for (int run = 0; run < started.size(); run++) {
					runs.add("{\"id\":%d,\"display_title\":\"Feature request %s\"}".formatted(run + 1, key(run)));
				}
				reply(exchange, 200, "{\"workflow_runs\":[" + String.join(",", runs) + "]}");
			}
			else if (path.endsWith("/artifacts")) {
				reply(exchange, 200, results.get(finished) == null ? "{\"artifacts\":[]}"
						: "{\"artifacts\":[{\"id\":5,\"expired\":false}]}");
			}
			else if (path.equals("artifacts/5/zip")) {
				exchange.getResponseHeaders().add("Location", address() + "/storage/result.zip");
				reply(exchange, 302, new byte[0]);
			}
			else {
				boolean done = path.equals("runs/" + finished);
				reply(exchange, 200, "{\"status\":\"" + (done ? "completed" : "in_progress") + "\"}");
			}
		}

		private static String authorization(HttpExchange exchange) {
			String value = exchange.getRequestHeaders().getFirst("Authorization");
			return value == null ? "none" : value;
		}

		private static void reply(HttpExchange exchange, int status, String body) throws IOException {
			reply(exchange, status, body.getBytes(StandardCharsets.UTF_8));
		}

		private static void reply(HttpExchange exchange, int status, byte[] body) throws IOException {
			exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
			if (body.length > 0) {
				exchange.getResponseBody().write(body);
			}
			exchange.close();
		}

		private static byte[] zip(String result) throws IOException {
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
				zip.putNextEntry(new ZipEntry("result.json"));
				zip.write(result.getBytes(StandardCharsets.UTF_8));
			}
			return bytes.toByteArray();
		}

	}

}
