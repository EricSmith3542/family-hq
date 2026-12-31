package org.familyhq;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCrypt;
import org.springframework.test.web.servlet.client.RestTestClient;

/** Two people with accounts, Alex and Sam. */
@TestComponent
public class TestPeople implements ApplicationRunner {

	public static final UUID ALEX = UUID.fromString("00000000-0000-4000-8000-00000000000a");

	public static final UUID SAM = UUID.fromString("00000000-0000-4000-8000-00000000000b");

	public static final String PASSWORD = "a password for tests";

	private final JdbcClient jdbc;

	TestPeople(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public void run(ApplicationArguments args) {
		add(ALEX, "Alex");
		add(SAM, "Sam");
	}

	private void add(UUID id, String name) {
		jdbc.sql("INSERT INTO household_member (id, name) VALUES (?, ?)").params(id, name).update();
		// Quicker to check than a real one, which is slow on purpose.
		jdbc.sql("INSERT INTO password (member_id, hash) VALUES (?, ?)")
				.params(id, BCrypt.hashpw(PASSWORD, BCrypt.gensalt(4)))
				.update();
	}

	/** A signed-in browser, going through the same steps as the web app. */
	public static class Browser {

		private final RestTestClient client;

		private final String cookie;

		public final UUID deviceId;

		public final String token;

		private Browser(RestTestClient client, String name, String deviceName) {
			this.client = client;
			var reply = client.post().uri("/api/session/sign-in").contentType(MediaType.APPLICATION_JSON)
					.body(Map.of("name", name, "password", PASSWORD, "deviceName", deviceName)).exchange()
					.expectStatus().isOk().expectBody(Map.class).returnResult();
			this.cookie = reply.getResponseHeaders().getFirst(HttpHeaders.SET_COOKIE).split(";")[0];
			this.deviceId = UUID.fromString((String) reply.getResponseBody().get("deviceId"));
			this.token = (String) askForToken().expectStatus().isOk().expectBody(Map.class).returnResult()
					.getResponseBody().get("token");
			assertThat(token).isNotBlank();
		}

		public static Browser signIn(RestTestClient client, String name) {
			return new Browser(client, name, name + "'s phone");
		}

		public RestTestClient.ResponseSpec askForToken() {
			return client.post().uri("/api/session/token").header(HttpHeaders.COOKIE, cookie).exchange();
		}

		public RestTestClient.ResponseSpec post(String path, Object body) {
			return client.post().uri(path).header("Authorization", "Bearer " + token)
					.contentType(MediaType.APPLICATION_JSON).body(body).exchange();
		}

		public RestTestClient.ResponseSpec get(String path) {
			return client.get().uri(path).header("Authorization", "Bearer " + token).exchange();
		}

	}

}
