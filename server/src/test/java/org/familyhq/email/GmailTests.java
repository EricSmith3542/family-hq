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
import java.util.UUID;

import org.familyhq.FakeService;
import org.familyhq.FakeService.Reply;
import org.familyhq.FakeService.Request;
import org.familyhq.TestDatabase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.util.UriComponentsBuilder;

/** Connecting and reading Gmail, against a stand-in for Google. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "family-hq.made-up-people=true", "family-hq.google.client-id=test-client",
				"family-hq.google.client-secret=test-secret",
				"family-hq.google.token-key=00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff" })
@Import(TestDatabase.class)
class GmailTests {

	private static final UUID ALEX_ID = UUID.fromString("00000000-0000-4000-8000-00000000000a");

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

	@BeforeEach
	void setUp() {
		client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
		jdbc.sql("DELETE FROM google_connection").update();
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
		String url = signInUrl("Alex");
		assertThat(url).startsWith("https://accounts.google.com/");
		assertThat(URLDecoder.decode(url, StandardCharsets.UTF_8))
				.contains("scope=https://www.googleapis.com/auth/gmail.readonly&",
						"redirect_uri=http://127.0.0.1:8000/gmail-connected&");
	}

	@Test
	void aConnectedMailboxCanBeSearchedAndRead() {
		connect("Alex", stateFrom(signInUrl("Alex"))).expectStatus().isNoContent();
		assertThat(google.requests().getFirst().body()).isEqualTo("client_id=test-client&client_secret=test-secret"
				+ "&grant_type=authorization_code&code=code-1"
				+ "&redirect_uri=http%3A%2F%2F127.0.0.1%3A8000%2Fgmail-connected");
		Mailbox mailbox = mailboxes.of(ALEX_ID).orElseThrow();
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
		connect("Alex", stateFrom(signInUrl("Alex")));
		google.answerWith(request -> answer(request, GoogleClient.READ_ONLY));

		assertThat(mailboxes.of(ALEX_ID).orElseThrow().search(List.of("receipt"), Instant.EPOCH).limit(2)).hasSize(2);

		assertThat(google.requests()).noneMatch(request -> request.target().contains("pageToken"));
	}

	@Test
	void thePermissionIsSavedEncrypted() {
		connect("Alex", stateFrom(signInUrl("Alex")));

		byte[] saved = jdbc.sql("SELECT refresh_token FROM google_connection").query((row, n) -> row.getBytes(1)).single();
		assertThat(new String(saved, StandardCharsets.ISO_8859_1)).doesNotContain("long-lived");
	}

	@Test
	void onlyThePersonWhoStartedCanFinishAndOnlyOnce() {
		String state = stateFrom(signInUrl("Alex"));
		connect("Sam", state).expectStatus().isBadRequest();
		connect("Alex", state).expectStatus().isBadRequest();
		connect("Alex", "made-up").expectStatus().isBadRequest();

		assertThat(jdbc.sql("SELECT count(*) FROM google_connection").query(Integer.class).single()).isZero();
	}

	@Test
	void connectingFailsIfReadingEmailWasNotAllowed() {
		google.answerWith(request -> answer(request, "openid"));

		connect("Alex", stateFrom(signInUrl("Alex"))).expectStatus().isEqualTo(422);
	}

	@Test
	void expiredPermissionMeansConnectingAgain() {
		connect("Alex", stateFrom(signInUrl("Alex")));
		google.answerWith(request -> new Reply(400, "{\"error\":\"invalid_grant\"}"));

		assertThatExceptionOfType(MailboxException.class).isThrownBy(() -> mailboxes.of(ALEX_ID))
				.satisfies(ex -> assertThat(ex.mustReconnect()).isTrue());
	}

	@Test
	void anOutageDoesNotMeanConnectingAgain() {
		connect("Alex", stateFrom(signInUrl("Alex")));
		google.answerWith(request -> new Reply(503, "{}"));

		assertThatExceptionOfType(MailboxException.class).isThrownBy(() -> mailboxes.of(ALEX_ID))
				.satisfies(ex -> assertThat(ex.mustReconnect()).isFalse());
	}

	@Test
	void eachPersonSeesOnlyTheirOwnConnectionAndDisconnectingTellsGoogle() {
		connect("Alex", stateFrom(signInUrl("Alex")));
		get("Alex", "/api/email/mailbox").expectBody().jsonPath("$.kind").isEqualTo("GMAIL").jsonPath("$.address")
				.isEqualTo("alex@example.com");
		get("Sam", "/api/email/mailbox").expectBody().jsonPath("$.kind").isEqualTo("MADE_UP").jsonPath("$.address")
				.isEmpty();

		client.post().uri("/api/email/google/disconnect").header("Authorization", bearer("Alex")).exchange()
				.expectStatus().isNoContent();

		get("Alex", "/api/email/mailbox").expectBody().jsonPath("$.kind").isEqualTo("MADE_UP");
		assertThat(google.requests()).anySatisfy(request -> {
			assertThat(request.target()).isEqualTo("/revoke");
			assertThat(request.body()).isEqualTo("token=long-lived");
		});
	}

	private String signInUrl(String person) {
		Map<?, ?> body = get(person, "/api/email/google/sign-in?returnTo=http://127.0.0.1:8000/gmail-connected")
				.expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
		return (String) body.get("url");
	}

	private static String stateFrom(String url) {
		return UriComponentsBuilder.fromUriString(url).build().getQueryParams().getFirst("state");
	}

	private RestTestClient.ResponseSpec connect(String person, String state) {
		return client.post().uri("/api/email/google/connect").header("Authorization", bearer(person))
				.contentType(MediaType.APPLICATION_JSON).body(Map.of("code", "code-1", "state", state)).exchange();
	}

	private RestTestClient.ResponseSpec get(String person, String path) {
		return client.get().uri(path).header("Authorization", bearer(person)).exchange();
	}

	private String bearer(String name) {
		return "Bearer " + client.post().uri("/api/made-up-people/token?name=" + name).exchange()
				.expectBody(Map.class).returnResult().getResponseBody().get("token");
	}

}
