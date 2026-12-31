package org.familyhq.lists;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.RestTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({ TestDatabase.class, TestPeople.class })
class ChangeEndpointTests {

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcClient jdbc;

	private RestTestClient client;

	@BeforeEach
	void setUp() {
		client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
	}

	@Test
	void savesAChangeAsThePersonInTheToken() {
		UUID item = UUID.randomUUID();

		send(tokenFor("Alex"), createItem(item)).expectStatus().isNoContent();

		assertThat(jdbc.sql("SELECT name FROM list_item JOIN household_member m ON m.id = title_member_id "
				+ "WHERE list_item.id = ?").param(item).query(String.class).single()).isEqualTo("Alex");
	}

	@Test
	void recordsWhoMadeAChangeAndFromWhichDevice() {
		TestPeople.Browser sam = TestPeople.Browser.signIn(client, "Sam");
		UUID item = UUID.randomUUID();
		send(sam.token, createItem(item)).expectStatus().isNoContent();

		assertThat(jdbc.sql("SELECT member_id || ' ' || device_id || ' ' || type FROM saved_change WHERE target_id = ?")
				.param(item).query(String.class).single())
				.isEqualTo(TestPeople.SAM + " " + sam.deviceId + " CREATE");
	}

	@Test
	void refusesChangesWithoutAValidToken() {
		String token = tokenFor("Alex");
		String[] parts = token.split("\\.");
		String unsigned = parts[0] + "." + parts[1] + ".";
		String altered = parts[0] + "." + parts[1].substring(0, parts[1].length() - 2) + "xx." + parts[2];

		client.post().uri("/api/changes").contentType(MediaType.APPLICATION_JSON).body(createItem(UUID.randomUUID()))
				.exchange().expectStatus().isUnauthorized();
		send(unsigned, createItem(UUID.randomUUID())).expectStatus().isUnauthorized();
		send(altered, createItem(UUID.randomUUID())).expectStatus().isUnauthorized();
	}

	@Test
	void nobodyCanDismissAnotherPersonsNotice() {
		UUID notice = UUID.randomUUID();
		jdbc.sql("INSERT INTO notice (id, member_id, kind, item_title) VALUES (?, ?, 'REJECTED', 'x')")
				.params(notice, TestPeople.SAM).update();

		send(tokenFor("Alex"), change(notice, "DISMISS_NOTICE")).expectStatus().isNoContent();
		assertThat(isDismissed(notice)).isFalse();

		send(tokenFor("Sam"), change(notice, "DISMISS_NOTICE")).expectStatus().isNoContent();
		assertThat(isDismissed(notice)).isTrue();
	}

	@Test
	void publicKeysDoNotIncludeThePrivateHalf() {
		client.get().uri("/internal/public-keys").exchange().expectStatus().isOk()
				.expectBody().jsonPath("$.keys[0].n").exists().jsonPath("$.keys[0].d").doesNotExist();
	}

	private boolean isDismissed(UUID notice) {
		return jdbc.sql("SELECT dismissed_at IS NOT NULL FROM notice WHERE id = ?").param(notice)
				.query(Boolean.class).single();
	}

	private RestTestClient.ResponseSpec send(String token, Map<String, Object> body) {
		return client.post().uri("/api/changes").header("Authorization", "Bearer " + token)
				.contentType(MediaType.APPLICATION_JSON).body(body).exchange();
	}

	private static Map<String, Object> createItem(UUID item) {
		return Map.of("changes", java.util.List.of(Map.of("id", UUID.randomUUID(),
				"type", "CREATE", "targetId", item, "seenVersion", 0, "title", "Milk", "done", false)));
	}

	private static Map<String, Object> change(UUID target, String type) {
		return Map.of("changes", java.util.List.of(
				Map.of("id", UUID.randomUUID(), "type", type, "targetId", target, "seenVersion", 0)));
	}

	private String tokenFor(String name) {
		return TestPeople.Browser.signIn(client, name).token;
	}

}
