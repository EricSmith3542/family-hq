package org.familyhq.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import org.familyhq.TestDatabase;
import org.familyhq.TestPeople;
import org.familyhq.TestPeople.Browser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCrypt;
import org.springframework.test.web.servlet.client.RestTestClient;

/** The rules in docs/decisions/0005-accounts-and-privacy.md. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({ TestDatabase.class, TestPeople.class })
class AccountTests {

	@LocalServerPort
	private int port;

	@Autowired
	private Accounts accounts;

	@Autowired
	private JdbcClient jdbc;

	private RestTestClient client;

	@BeforeEach
	void setUp() {
		client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
		jdbc.sql("DELETE FROM device").update();
		jdbc.sql("UPDATE password SET failed_attempts = 0, locked_until = NULL").update();
	}

	@Test
	void signsInWithTheRightPasswordOnly() {
		signIn("Alex", TestPeople.PASSWORD).expectStatus().isOk().expectBody().jsonPath("$.name").isEqualTo("Alex");
		signIn(" alex ", TestPeople.PASSWORD).expectStatus().isOk();

		signIn("Alex", "the wrong password").expectStatus().isUnauthorized();
		signIn("Nobody", TestPeople.PASSWORD).expectStatus().isUnauthorized();
		signIn("Alex", "").expectStatus().isUnauthorized();
	}

	@Test
	void someoneWithoutAPasswordCannotSignIn() {
		jdbc.sql("INSERT INTO household_member (id, name) VALUES (gen_random_uuid(), 'Old') ON CONFLICT DO NOTHING")
				.update();

		signIn("Old", "").expectStatus().isUnauthorized();
		signIn("Old", "nobody has this password").expectStatus().isUnauthorized();
	}

	@Test
	void theDevicesKeyIsHiddenFromThePageAndFromOtherWebsites() {
		String cookie = signIn("Alex", TestPeople.PASSWORD).expectBody().returnResult().getResponseHeaders()
				.getFirst(HttpHeaders.SET_COOKIE);

		assertThat(cookie).contains("HttpOnly", "Secure", "SameSite=Strict", "Path=/api/session");
		String key = cookie.substring(cookie.indexOf('=') + 1, cookie.indexOf(';'));
		assertThat(jdbc.sql("SELECT encode(key_hash, 'escape') FROM device").query(String.class).single())
				.doesNotContain(key);
	}

	@Test
	void anAccountCanHaveManyDevices() {
		Browser phone = Browser.signIn(client, "Alex");
		Browser laptop = Browser.signIn(client, "Alex");

		phone.get("/api/devices").expectStatus().isOk().expectBody().jsonPath("$.length()").isEqualTo(2);
		laptop.get("/api/devices").expectStatus().isOk();
	}

	@Test
	void signingInAgainReplacesTheSameDevice() {
		String cookie = signIn("Alex", TestPeople.PASSWORD).expectBody().returnResult().getResponseHeaders()
				.getFirst(HttpHeaders.SET_COOKIE).split(";")[0];
		client.post().uri("/api/session/sign-in").header(HttpHeaders.COOKIE, cookie)
				.contentType(MediaType.APPLICATION_JSON).body(details("Sam", TestPeople.PASSWORD)).exchange()
				.expectStatus().isOk();

		assertThat(jdbc.sql("SELECT count(*) FROM device").query(Integer.class).single()).isEqualTo(1);
	}

	@Test
	void anyoneCanSignOutALostDeviceAndItStopsWorkingAtOnce() {
		Browser lost = Browser.signIn(client, "Alex");
		Browser kept = Browser.signIn(client, "Alex");
		Browser sam = Browser.signIn(client, "Sam");

		signOut(sam, lost, TestPeople.PASSWORD).expectStatus().isNoContent();

		// Its token has minutes left, but no longer works.
		lost.get("/api/devices").expectStatus().isUnauthorized();
		lost.post("/api/changes", Map.of("changes", java.util.List.of())).expectStatus().isUnauthorized();
		lost.askForToken().expectStatus().isUnauthorized();
		kept.get("/api/devices").expectStatus().isOk();
	}

	@Test
	void signingOutAnotherDeviceNeedsYourOwnPassword() {
		jdbc.sql("UPDATE password SET hash = ? WHERE member_id = ?")
				.params(BCrypt.hashpw("only Sam knows this", BCrypt.gensalt(4)), TestPeople.SAM).update();
		try {
			Browser stolen = Browser.signIn(client, "Alex");
			Browser other = Browser.signIn(client, "Alex");

			signOut(stolen, other, "a wrong password").expectStatus().isForbidden();
			signOut(stolen, other, "only Sam knows this").expectStatus().isForbidden();
			stolen.post("/api/devices/" + other.deviceId + "/sign-out", Map.of()).expectStatus().isBadRequest();
			other.get("/api/devices").expectStatus().isOk();
			// A wrong password does not sign out the person who typed it either.
			stolen.get("/api/devices").expectStatus().isOk();
		}
		finally {
			jdbc.sql("UPDATE password SET hash = ? WHERE member_id = ?")
					.params(BCrypt.hashpw(TestPeople.PASSWORD, BCrypt.gensalt(4)), TestPeople.SAM).update();
		}
	}

	@Test
	void aStolenDeviceCannotBeUsedToGuessThePassword() {
		Browser stolen = Browser.signIn(client, "Alex");
		Browser other = Browser.signIn(client, "Alex");
		for (int attempt = 0; attempt < 10; attempt++) {
			signOut(stolen, other, "a wrong password").expectStatus().isForbidden();
		}

		signOut(stolen, other, TestPeople.PASSWORD).expectStatus().isEqualTo(429).expectHeader().exists("Retry-After");
		other.get("/api/devices").expectStatus().isOk();

		// Only the stolen device has to wait.
		signIn("Alex", TestPeople.PASSWORD).expectStatus().isOk();
		signOut(stolen, other, TestPeople.PASSWORD).expectStatus().isEqualTo(429);
		signOut(other, stolen, TestPeople.PASSWORD).expectStatus().isNoContent();
	}

	@Test
	void aLostDeviceCanBeSignedOutWhileSigningInIsLocked() {
		Browser lost = Browser.signIn(client, "Alex");
		Browser sam = Browser.signIn(client, "Sam");
		for (int attempt = 0; attempt < 10; attempt++) {
			signIn("Sam", "the wrong password").expectStatus().isUnauthorized();
		}

		signOut(sam, lost, TestPeople.PASSWORD).expectStatus().isNoContent();

		lost.get("/api/devices").expectStatus().isUnauthorized();
		// Confirming the password there does not end the wait here.
		signIn("Sam", TestPeople.PASSWORD).expectStatus().isEqualTo(429);
	}

	@Test
	void theRightPasswordResetsTheDevicesCount() {
		Browser sam = Browser.signIn(client, "Sam");
		for (int round = 0; round < 2; round++) {
			Browser lost = Browser.signIn(client, "Alex");
			for (int attempt = 0; attempt < 9; attempt++) {
				signOut(sam, lost, "a wrong password").expectStatus().isForbidden();
			}
			signOut(sam, lost, TestPeople.PASSWORD).expectStatus().isNoContent();
		}
	}

	@Test
	void signingOutThisDeviceEndsIt() {
		Browser phone = Browser.signIn(client, "Alex");
		phone.post("/api/session/sign-out", Map.of()).expectStatus().isNoContent();

		phone.get("/api/devices").expectStatus().isUnauthorized();
		phone.askForToken().expectStatus().isUnauthorized();
	}

	@Test
	void nothingWorksWithoutSigningIn() {
		client.get().uri("/api/devices").exchange().expectStatus().isUnauthorized();
		client.post().uri("/api/session/token").exchange().expectStatus().isUnauthorized();
		client.post().uri("/api/session/token").header(HttpHeaders.COOKIE, "family-hq-device=made-up").exchange()
				.expectStatus().isUnauthorized();
		client.post().uri("/api/session/sign-out").exchange().expectStatus().isUnauthorized();
	}

	@Test
	void tooManyWrongPasswordsMeansWaitingEvenWithTheRightOne() {
		for (int attempt = 0; attempt < 10; attempt++) {
			signIn("Alex", "the wrong password").expectStatus().isUnauthorized();
		}

		signIn("Alex", TestPeople.PASSWORD).expectStatus().isEqualTo(429).expectHeader().exists("Retry-After");
		signIn("Sam", TestPeople.PASSWORD).expectStatus().isOk();

		waitIsOver();
		signIn("Alex", "the wrong password").expectStatus().isUnauthorized();
		assertThat(minutesToWait()).isEqualTo(2);
		waitIsOver();
		signIn("Alex", TestPeople.PASSWORD).expectStatus().isOk();
		signIn("Alex", "the wrong password").expectStatus().isUnauthorized();
		signIn("Alex", TestPeople.PASSWORD).expectStatus().isOk();
	}

	@Test
	void theWaitNeverGoesOverFifteenMinutes() {
		jdbc.sql("UPDATE password SET failed_attempts = 5000").update();
		signIn("Alex", "the wrong password").expectStatus().isUnauthorized();

		assertThat(minutesToWait()).isEqualTo(15);
	}

	@Test
	void sendingManyGuessesAtOnceDoesNotGetExtraTries() throws Exception {
		assertThat(checkedOutOf25(() -> signIn("Alex", "the wrong password"), 401)).isEqualTo(10);

		Browser stolen = Browser.signIn(client, "Sam");
		assertThat(checkedOutOf25(() -> signOut(stolen, stolen, "a wrong password"), 403)).isEqualTo(10);
	}

	/** Sends 25 guesses at once and counts the replies saying that the password was wrong. */
	private static int checkedOutOf25(Supplier<RestTestClient.ResponseSpec> request, int wrong) throws Exception {
		try (var threads = Executors.newFixedThreadPool(25)) {
			Callable<Integer> guess = () -> request.get().returnResult().getStatus().value();
			var answers = threads.invokeAll(IntStream.range(0, 25).mapToObj(i -> guess).toList());
			int checked = 0;
			for (var answer : answers) {
				checked += answer.get() == wrong ? 1 : 0;
			}
			return checked;
		}
	}

	@Test
	void aNewPasswordSignsOutEveryDeviceOfThatPerson() {
		Browser alex = Browser.signIn(client, "Alex");
		Browser sam = Browser.signIn(client, "Sam");
		String oldHash = jdbc.sql("SELECT hash FROM password WHERE member_id = ?").param(TestPeople.ALEX)
				.query(String.class).single();

		accounts.setPassword("ALEX", "a completely new one");

		alex.get("/api/devices").expectStatus().isUnauthorized();
		sam.get("/api/devices").expectStatus().isOk();
		signIn("Alex", TestPeople.PASSWORD).expectStatus().isUnauthorized();
		signIn("Alex", "a completely new one").expectStatus().isOk();
		jdbc.sql("UPDATE password SET hash = ? WHERE member_id = ?").params(oldHash, TestPeople.ALEX).update();
	}

	@Test
	void refusesPoorNamesAndPasswords() {
		assertThatThrownBy(() -> accounts.setPassword(" ", "a good password")).hasMessageContaining("name");
		assertThatThrownBy(() -> accounts.setPassword("Alex", "too short")).hasMessageContaining("at least 12");
		assertThatThrownBy(() -> accounts.setPassword("Alex", "é".repeat(37))).hasMessageContaining("too long");
	}

	private static RestTestClient.ResponseSpec signOut(Browser from, Browser device, String password) {
		return from.post("/api/devices/" + device.deviceId + "/sign-out", Map.of("password", password));
	}

	private RestTestClient.ResponseSpec signIn(String name, String password) {
		return client.post().uri("/api/session/sign-in").contentType(MediaType.APPLICATION_JSON)
				.body(details(name, password)).exchange();
	}

	private static Map<String, String> details(String name, String password) {
		return Map.of("name", name, "password", password, "deviceName", "Test phone");
	}

	private void waitIsOver() {
		jdbc.sql("UPDATE password SET locked_until = now()").update();
	}

	private int minutesToWait() {
		return jdbc.sql("SELECT round(extract(epoch FROM locked_until - now()) / 60)::int FROM password "
				+ "WHERE member_id = ?").param(TestPeople.ALEX).query(Integer.class).single();
	}

}
