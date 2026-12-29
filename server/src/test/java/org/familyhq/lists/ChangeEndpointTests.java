package org.familyhq.lists;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;

import org.familyhq.TestDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.RestTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "family-hq.made-up-people=true")
@Import(TestDatabase.class)
class ChangeEndpointTests {

	private static final String SAM_ID = "00000000-0000-4000-8000-00000000000b";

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
		jdbc.sql("INSERT INTO notice (id, member_id, kind, item_title) VALUES (?, ?::uuid, 'REJECTED', 'x')")
				.params(notice, SAM_ID).update();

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
		return Map.of("deviceId", UUID.randomUUID(), "changes", java.util.List.of(Map.of("id", UUID.randomUUID(),
				"type", "CREATE", "targetId", item, "seenVersion", 0, "title", "Milk", "done", false)));
	}

	private static Map<String, Object> change(UUID target, String type) {
		return Map.of("deviceId", UUID.randomUUID(), "changes", java.util.List.of(
				Map.of("id", UUID.randomUUID(), "type", type, "targetId", target, "seenVersion", 0)));
	}

	@SuppressWarnings("unchecked")
	private String tokenFor(String name) {
		return (String) client.post().uri("/api/made-up-people/token?name=" + name).exchange()
				.expectBody(Map.class).returnResult().getResponseBody().get("token");
	}

}
