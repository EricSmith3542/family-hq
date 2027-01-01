package org.familyhq.meals;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.sun.net.httpserver.HttpServer;
import org.familyhq.TestDatabase;
import org.familyhq.TestPeople;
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
import tools.jackson.databind.json.JsonMapper;

/** Uses the same requests as the web app, and a made-up Claude. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "family-hq.push.check-every=1h", "family-hq.reminders.check-every=1h",
				"family-hq.subscriptions.check-every=1h", "family-hq.ai.key=made-up-key" })
@Import({ TestDatabase.class, TestPeople.class })
class MealsEndpointTests {

	private static final String PHOTO = Base64.getEncoder()
			.encodeToString(new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1 });

	private static final FakeClaude claude = new FakeClaude();

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcClient jdbc;

	private TestPeople.Browser alex;

	private TestPeople.Browser sam;

	private final UUID eggs = UUID.randomUUID();

	private final UUID omelette = UUID.randomUUID();

	@DynamicPropertySource
	static void useFakeClaude(DynamicPropertyRegistry registry) {
		registry.add("family-hq.ai.url", claude::address);
	}

	@AfterAll
	static void stop() {
		claude.server.stop(0);
	}

	@BeforeEach
	void setUp() {
		RestTestClient client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
		jdbc.sql("DELETE FROM pantry_item").update();
		jdbc.sql("DELETE FROM recipe").update();
		jdbc.sql("DELETE FROM ai_use").update();
		claude.reset();
		alex = TestPeople.Browser.signIn(client, "Alex");
		sam = TestPeople.Browser.signIn(client, "Sam");
	}

	@Test
	void stockIsAddedOnceEditedAndRemoved() {
		addStock(alex, eggs, "Eggs", false);
		addStock(alex, eggs, "Eggs", false); // Sent twice, such as after a lost answer.
		sam.get("/api/meals").expectStatus().isOk().expectBody()
				.jsonPath("$.isAiSetUp").isEqualTo(true)
				.jsonPath("$.stock.length()").isEqualTo(1)
				.jsonPath("$.stock[0].addedBy").isEqualTo("Alex");

		editStock(sam, 1, "Duck eggs", false).expectStatus().isNoContent();
		editStock(alex, 1, "Hen eggs", false).expectStatus().isEqualTo(409);
		removeStock(alex, 1).expectStatus().isEqualTo(409);
		assertThat(stock(alex)).containsExactly("Duck eggs");

		removeStock(alex, 2).expectStatus().isNoContent();
		removeStock(sam, 2).expectStatus().isNoContent();
		assertThat(stock(sam)).isEmpty();
		// Sam had not seen that it was removed, so the edit brings it back. See decision 0004.
		editStock(sam, 2, "Duck eggs", false).expectStatus().isNoContent();
		assertThat(stock(alex)).containsExactly("Duck eggs");
	}

	@Test
	void recipesAreAddedOnceEditedAndDeleted() {
		addRecipe(alex, "Omelette", false).expectStatus().isNoContent();
		addRecipe(alex, "Omelette", false).expectStatus().isNoContent();
		addRecipe(alex, "Frittata", false).expectStatus().isEqualTo(409);
		sam.get("/api/meals").expectBody()
				.jsonPath("$.recipes.length()").isEqualTo(1)
				.jsonPath("$.recipes[0].ingredients[0].name").isEqualTo("eggs");

		sam.post(recipePath(), Map.of("version", 1, "details", recipe("Frittata", false)))
				.expectStatus().isNoContent();
		alex.post(recipePath() + "/delete", Map.of("version", 1)).expectStatus().isEqualTo(409);
		alex.post(recipePath() + "/delete", Map.of("version", 2)).expectStatus().isNoContent();
		assertThat(recipes(sam)).isEmpty();
		addRecipe(alex, "Omelette", false).expectStatus().isEqualTo(409);

		sam.post(recipePath(), Map.of("version", 2, "details", recipe("Frittata", false)))
				.expectStatus().isNoContent();
		assertThat(recipes(alex)).containsExactly("Frittata");
	}

	@Test
	void privateEntriesAreHiddenFromEveryoneElse() {
		addStock(alex, eggs, "Eggs", true);
		addRecipe(alex, "Omelette", true).expectStatus().isNoContent();

		assertThat(stock(sam)).isEmpty();
		assertThat(recipes(sam)).isEmpty();
		editStock(sam, 1, "Eggs", false).expectStatus().isNotFound();
		removeStock(sam, 1).expectStatus().isNotFound();
		sam.post(recipePath(), Map.of("version", 1, "details", recipe("Omelette", false)))
				.expectStatus().isNotFound();
		sam.post(recipePath() + "/delete", Map.of("version", 1)).expectStatus().isNotFound();
		// Using the same ids reveals nothing and changes nothing.
		addStock(sam, eggs, "Bread", false);
		addRecipe(sam, "Toast", false).expectStatus().isNoContent();
		assertThat(stock(sam)).isEmpty();
		assertThat(recipes(alex)).containsExactly("Omelette");

		editStock(alex, 1, "Eggs", false).expectStatus().isNoContent();
		assertThat(stock(sam)).containsExactly("Eggs");
		// Shared things cannot be made private again.
		editStock(sam, 2, "Eggs", true).expectStatus().isNoContent();
		assertThat(stock(alex)).containsExactly("Eggs");
		assertThat(stock(sam)).containsExactly("Eggs");
	}

	@Test
	void refusesDetailsThatMakeNoSense() {
		for (Map<String, ?> wrong : List.of(Map.of("name", " "), Map.of("name", "x".repeat(101)),
				Map.of("name", "Eggs", "quantity", "x".repeat(51)))) {
			Map<String, Object> item = new HashMap<>(wrong);
			item.put("id", eggs);
			alex.post("/api/meals/stock", Map.of("items", List.of(item), "isPrivate", false))
					.expectStatus().isBadRequest();
		}
		alex.post("/api/meals/stock", Map.of("items", List.of(Map.of("id", eggs, "name", "Eggs"))))
				.expectStatus().isBadRequest();
		alex.post("/api/meals/stock", Map.of("items", List.of(), "isPrivate", false)).expectStatus().isBadRequest();
		addRecipe(alex, "x".repeat(101), false).expectStatus().isBadRequest();
		for (String image : List.of("not base64!", Base64.getEncoder().encodeToString("a png".getBytes()),
				"A".repeat(7_000_000))) {
			alex.post("/api/meals/receipt", Map.of("image", image)).expectStatus().isBadRequest();
		}
		assertThat(stock(alex)).isEmpty();
		assertThat(claude.requests).isEmpty();
	}

	@Test
	void readingAReceiptSavesNoFood() {
		claude.text = "{\"items\":[{\"name\":\"Milk\",\"quantity\":\"1 litre\"}]}";

		alex.post("/api/meals/receipt", Map.of("image", PHOTO)).expectStatus().isOk().expectBody()
				.jsonPath("$.items[0].name").isEqualTo("Milk");

		assertThat(stock(alex)).isEmpty();
	}

	@Test
	void saysWhenClaudeFails() {
		claude.stopReason = "refusal";
		alex.post("/api/meals/receipt", Map.of("image", PHOTO)).expectStatus().isEqualTo(502);
		claude.stopReason = "end_turn";
		claude.text = "not JSON";
		alex.post("/api/meals/receipt", Map.of("image", PHOTO)).expectStatus().isEqualTo(502);
	}

	@Test
	void eachPersonHasADailyLimit() {
		claude.text = "{\"items\":[]}";
		for (int count = 0; count < AiRequests.DAILY_LIMIT; count++) {
			alex.post("/api/meals/receipt", Map.of("image", PHOTO)).expectStatus().isOk();
		}
		alex.post("/api/meals/receipt", Map.of("image", PHOTO)).expectStatus().isEqualTo(429);
		assertThat(claude.requests).hasSize(AiRequests.DAILY_LIMIT);
		sam.post("/api/meals/receipt", Map.of("image", PHOTO)).expectStatus().isOk();

		jdbc.sql("UPDATE ai_use SET used_at = now() - interval '25 hours'").update();
		alex.post("/api/meals/receipt", Map.of("image", PHOTO)).expectStatus().isOk();
	}

	@Test
	void ideasAreKeptUntilTheStockChangesAndUseOnlyWhatThePersonCanSee() {
		claude.text = "{\"recipes\":[{\"title\":\"Toast\",\"ingredients\":[],\"steps\":\"1. Toast.\"}]}";
		ideas(alex, false).expectStatus().isOk().expectBody().jsonPath("$.recipes.length()").isEqualTo(0);
		assertThat(claude.requests).isEmpty();

		addStock(alex, eggs, "Bread", false);
		addStock(alex, UUID.randomUUID(), "Truffles", true);
		ideas(alex, false).expectBody().jsonPath("$.recipes[0].title").isEqualTo("Toast");
		ideas(alex, false).expectStatus().isOk();
		assertThat(claude.requests).singleElement().asString().contains("Bread", "Truffles");

		ideas(alex, true).expectStatus().isOk();
		assertThat(claude.requests).hasSize(2);
		// Alex's are never given to Sam, and Sam's request leaves out what is private to Alex.
		ideas(sam, false).expectStatus().isOk();
		assertThat(claude.requests).hasSize(3);
		assertThat(claude.requests.getLast()).contains("Bread").doesNotContain("Truffles");

		addStock(alex, UUID.randomUUID(), "Jam", false);
		ideas(alex, false).expectStatus().isOk();
		assertThat(claude.requests).hasSize(4);
	}

	private void addStock(TestPeople.Browser person, UUID id, String name, boolean isPrivate) {
		person.post("/api/meals/stock",
				Map.of("items", List.of(Map.of("id", id, "name", name)), "isPrivate", isPrivate))
				.expectStatus().isNoContent();
	}

	private RestTestClient.ResponseSpec editStock(TestPeople.Browser person, int version, String name,
			boolean isPrivate) {
		return person.post("/api/meals/stock/" + eggs,
				Map.of("version", version, "details", Map.of("name", name, "isPrivate", isPrivate)));
	}

	private RestTestClient.ResponseSpec removeStock(TestPeople.Browser person, int version) {
		return person.post("/api/meals/stock/" + eggs + "/remove", Map.of("version", version));
	}

	private static Map<String, Object> recipe(String title, boolean isPrivate) {
		return Map.of("title", title, "ingredients", List.of(Map.of("name", "eggs", "quantity", "2")), "steps",
				"1. Cook.", "isPrivate", isPrivate);
	}

	private String recipePath() {
		return "/api/meals/recipes/" + omelette;
	}

	private RestTestClient.ResponseSpec addRecipe(TestPeople.Browser person, String title, boolean isPrivate) {
		return person.post("/api/meals/recipes", Map.of("id", omelette, "details", recipe(title, isPrivate)));
	}

	private static RestTestClient.ResponseSpec ideas(TestPeople.Browser person, boolean fresh) {
		return person.post("/api/meals/ideas", Map.of("fresh", fresh));
	}

	private static MealsController.Overview overview(TestPeople.Browser person) {
		return person.get("/api/meals").expectStatus().isOk().expectBody(MealsController.Overview.class)
				.returnResult().getResponseBody();
	}

	private static List<String> stock(TestPeople.Browser person) {
		return overview(person).stock().stream().map(MealsController.ListedStock::name).toList();
	}

	private static List<String> recipes(TestPeople.Browser person) {
		return overview(person).recipes().stream().map(MealsController.ListedRecipe::title).toList();
	}

	/** Answers every request with the same text, and remembers what it was sent. */
	private static class FakeClaude {

		private final HttpServer server;

		private final List<String> requests = Collections.synchronizedList(new ArrayList<>());

		private volatile String text;

		private volatile String stopReason;

		FakeClaude() {
			try {
				server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			}
			catch (IOException ex) {
				throw new IllegalStateException(ex);
			}
			server.createContext("/v1/messages", exchange -> {
				requests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
				byte[] body = JsonMapper.builder().build()
						.writeValueAsString(Map.of("stop_reason", stopReason, "content",
								List.of(Map.of("type", "text", "text", text))))
						.getBytes(StandardCharsets.UTF_8);
				exchange.sendResponseHeaders(200, body.length);
				exchange.getResponseBody().write(body);
				exchange.close();
			});
			server.start();
		}

		String address() {
			return "http://127.0.0.1:" + server.getAddress().getPort();
		}

		void reset() {
			requests.clear();
			text = "{}";
			stopReason = "end_turn";
		}

	}

}
