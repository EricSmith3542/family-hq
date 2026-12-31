package org.familyhq.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.familyhq.FakeService;
import org.familyhq.FakeService.Reply;
import org.familyhq.FakeService.Request;
import org.familyhq.TestDatabase;
import org.familyhq.TestPeople;
import org.familyhq.TestPeople.Browser;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.util.UriComponentsBuilder;

/** Connecting and reading Gmail, against a stand-in for Google. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "family-hq.email.made-up=true", "family-hq.address=https://hq-test.example.com", "family-hq.google.client-id=test-client",
				"family-hq.google.client-secret=test-secret",
				"family-hq.google.token-key=00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff" })
@Import({ TestDatabase.class, TestPeople.class })
class GmailTests {

	private static final FakeService google = start();

	private static FakeService start() {
		try {
			return new FakeService();
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

	@DynamicPropertySource
	static void useFakeGoogle(DynamicPropertyRegistry properties) {
		properties.add("family-hq.google.token-url", () -> google.url() + "/token");
		properties.add("family-hq.google.revoke-url", () -> google.url() + "/revoke");
		properties.add("family-hq.google.gmail-url", () -> google.url() + "/gmail");
	}

	@AfterAll
	static void stop() {
		google.close();
	}

	@LocalServerPort
	private int port;

	@Autowired
	private Mailboxes mailboxes;

	@Autowired
	private JdbcClient jdbc;

	private RestTestClient client;

	private Browser alex;

	private Browser sam;

	@BeforeEach
	void setUp() {
		client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
		jdbc.sql("DELETE FROM google_connection").update();
		jdbc.sql("DELETE FROM device").update();
		alex = Browser.signIn(client, "Alex");
		sam = Browser.signIn(client, "Sam");
		google.answerWith(request -> answer(request, GoogleClient.READ_ONLY));
	}

	private static Reply answer(Request request, String scope) {
		String target = request.target();
		if (target.equals("/token")) {
			return new Reply(200, """
					{"access_token":"short-lived","refresh_token":"long-lived","scope":"%s"}""".formatted(scope));
		}
		if (target.equals("/gmail/users/me/profile")) {
			return new Reply(200, "{\"emailAddress\":\"alex@example.com\"}");
		}
		if (target.startsWith("/gmail/users/me/messages?")) {
			return new Reply(200, target.contains("pageToken=next") ? "{\"messages\":[{\"id\":\"m3\"}]}"
					: "{\"messages\":[{\"id\":\"m1\"},{\"id\":\"m2\"}],\"nextPageToken\":\"next\"}");
		}
		if (target.startsWith("/gmail/users/me/messages/")) {
			return new Reply(200, """
					{"id":"m1","internalDate":"1790000000000","payload":{"mimeType":"multipart/alternative",
					"headers":[{"name":"From","value":"Streamly Billing <Billing@Streamly.example>"},
						{"name":"Subject","value":"Your receipt"}],
					"parts":[{"mimeType":"text/plain","body":{"data":"%s"}},
						{"mimeType":"text/html","headers":[{"name":"Content-Type","value":"text/html; charset=utf-8"}],
						"body":{"data":"%s"}}]}}""".formatted(base64("View this in a browser"),
					base64("<style>p{}</style><p>You paid <b>£9.99</b></p>")));
		}
		return new Reply(200, "{}");
	}

	private static String base64(String text) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
	}

	@Test
	void asksOnlyToReadEmail() {
		String url = signInUrl(alex);
		assertThat(url).startsWith("https://accounts.google.com/");
		assertThat(URLDecoder.decode(url, StandardCharsets.UTF_8))
				.contains("scope=https://www.googleapis.com/auth/gmail.readonly&",
						"redirect_uri=https://hq-test.example.com/gmail-connected&");
	}

	@Test
	void aConnectedMailboxCanBeSearchedAndRead() {
		connect(alex, stateFrom(signInUrl(alex))).expectStatus().isNoContent();
		assertThat(google.requests().getFirst().body()).isEqualTo("client_id=test-client&client_secret=test-secret"
				+ "&grant_type=authorization_code&code=code-1"
				+ "&redirect_uri=https%3A%2F%2Fhq-test.example.com%2Fgmail-connected");
		Mailbox mailbox = mailboxes.of(TestPeople.ALEX).orElseThrow();
		assertThat(google.requests()).last().satisfies(request -> assertThat(request.body())
				.endsWith("&grant_type=refresh_token&refresh_token=long-lived"));

		assertThat(mailbox.search(List.of("receipt", "free trial"), Instant.ofEpochSecond(1000)))
				.containsExactly("m1", "m2", "m3");
		assertThat(google.requests()).anySatisfy(request -> {
			assertThat(URLDecoder.decode(request.target(), StandardCharsets.UTF_8))
					.contains("q={\"receipt\" \"free trial\"} after:1000");
			assertThat(request.authorization()).isEqualTo("Bearer short-lived");
		});
		assertThat(mailbox.open("m1")).isEqualTo(new Email("m1", "billing@streamly.example", "Your receipt",
				Instant.ofEpochMilli(1790000000000L), "You paid £9.99"));
	}

	@Test
	void fetchesOnlyAsManyPagesAsNeeded() {
		connect(alex, stateFrom(signInUrl(alex)));
		google.answerWith(request -> answer(request, GoogleClient.READ_ONLY));

		assertThat(mailboxes.of(TestPeople.ALEX).orElseThrow().search(List.of("receipt"), Instant.EPOCH).limit(2)).hasSize(2);

		assertThat(google.requests()).noneMatch(request -> request.target().contains("pageToken"));
	}

	@Test
	void thePermissionIsSavedEncrypted() {
		connect(alex, stateFrom(signInUrl(alex)));

		byte[] saved = jdbc.sql("SELECT refresh_token FROM google_connection").query((row, n) -> row.getBytes(1)).single();
		assertThat(new String(saved, StandardCharsets.ISO_8859_1)).doesNotContain("long-lived");
	}

	@Test
	void onlyThePersonWhoStartedCanFinishAndOnlyOnce() {
		String state = stateFrom(signInUrl(alex));
		connect(sam, state).expectStatus().isBadRequest();
		connect(alex, state).expectStatus().isBadRequest();
		connect(alex, "made-up").expectStatus().isBadRequest();

		assertThat(connections()).isZero();
	}

	@Test
	void anotherDeviceCannotFinish() {
		String state = stateFrom(signInUrl(alex));
		connect(Browser.signIn(client, "Alex"), state).expectStatus().isBadRequest();

		assertThat(connections()).isZero();
	}

	@Test
	void theRequestCannotChooseWhereGoogleSendsTheAnswer() {
		String url = urlFrom(client.get()
				.uri("/api/email/google/sign-in?returnTo=https://evil.example/&redirect_uri=https://evil.example/")
				.header("Authorization", "Bearer " + alex.token)
				.header("Origin", "https://evil.example")
				.header("X-Forwarded-Host", "evil.example")
				.exchange());

		assertThat(URLDecoder.decode(url, StandardCharsets.UTF_8)).doesNotContain("evil")
				.contains("redirect_uri=https://hq-test.example.com/gmail-connected&");
	}

	@Test
	void aSignedOutDeviceGetsNothingButTheConnectionStays() {
		connect(alex, stateFrom(signInUrl(alex)));
		String state = stateFrom(signInUrl(alex));
		jdbc.sql("DELETE FROM device WHERE id = ?").param(alex.deviceId).update();

		alex.get("/api/email/mailbox").expectStatus().isUnauthorized();
		alex.get("/api/email/google/sign-in").expectStatus().isUnauthorized();
		connect(alex, state).expectStatus().isUnauthorized();
		alex.post("/api/email/google/disconnect", Map.of()).expectStatus().isUnauthorized();

		assertThat(connections()).isEqualTo(1);
		Browser.signIn(client, "Alex").get("/api/email/mailbox").expectBody().jsonPath("$.kind").isEqualTo("GMAIL");
	}

	@Test
	void connectingFailsIfReadingEmailWasNotAllowed() {
		google.answerWith(request -> answer(request, "openid"));

		connect(alex, stateFrom(signInUrl(alex))).expectStatus().isEqualTo(422);
	}

	@Test
	void expiredPermissionMeansConnectingAgain() {
		connect(alex, stateFrom(signInUrl(alex)));
		google.answerWith(request -> new Reply(400, "{\"error\":\"invalid_grant\"}"));

		assertThatExceptionOfType(MailboxException.class).isThrownBy(() -> mailboxes.of(TestPeople.ALEX))
				.satisfies(ex -> assertThat(ex.mustReconnect()).isTrue());
	}

	@Test
	void anOutageDoesNotMeanConnectingAgain() {
		connect(alex, stateFrom(signInUrl(alex)));
		google.answerWith(request -> new Reply(503, "{}"));

		assertThatExceptionOfType(MailboxException.class).isThrownBy(() -> mailboxes.of(TestPeople.ALEX))
				.satisfies(ex -> assertThat(ex.mustReconnect()).isFalse());
	}

	@Test
	void eachPersonSeesOnlyTheirOwnConnectionAndDisconnectingTellsGoogle() {
		connect(alex, stateFrom(signInUrl(alex)));
		alex.get("/api/email/mailbox").expectBody().jsonPath("$.kind").isEqualTo("GMAIL").jsonPath("$.address")
				.isEqualTo("alex@example.com");
		sam.get("/api/email/mailbox").expectBody().jsonPath("$.kind").isEqualTo("MADE_UP").jsonPath("$.address")
				.isEmpty();

		sam.post("/api/email/google/disconnect", Map.of()).expectStatus().isNoContent();
		alex.get("/api/email/mailbox").expectBody().jsonPath("$.kind").isEqualTo("GMAIL");
		alex.post("/api/email/google/disconnect", Map.of()).expectStatus().isNoContent();

		alex.get("/api/email/mailbox").expectBody().jsonPath("$.kind").isEqualTo("MADE_UP");
		assertThat(google.requests()).anySatisfy(request -> {
			assertThat(request.target()).isEqualTo("/revoke");
			assertThat(request.body()).isEqualTo("token=long-lived");
		});
	}

	private static String signInUrl(Browser person) {
		return urlFrom(person.get("/api/email/google/sign-in"));
	}

	private static String urlFrom(RestTestClient.ResponseSpec reply) {
		return (String) reply.expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody().get("url");
	}

	private static String stateFrom(String url) {
		return UriComponentsBuilder.fromUriString(url).build().getQueryParams().getFirst("state");
	}

	private static RestTestClient.ResponseSpec connect(Browser person, String state) {
		return person.post("/api/email/google/connect", Map.of("code", "code-1", "state", state));
	}

	private int connections() {
		return jdbc.sql("SELECT count(*) FROM google_connection").query(Integer.class).single();
	}

}
