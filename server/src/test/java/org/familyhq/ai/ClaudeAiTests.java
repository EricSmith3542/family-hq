package org.familyhq.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Against a made-up Claude on this computer. Nothing is sent anywhere else. */
class ClaudeAiTests {

	private static final byte[] IMAGE = { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1 };

	private final JsonMapper json = JsonMapper.builder().build();

	private HttpServer server;

	private volatile int status = 200;

	private volatile String reply;

	private volatile Headers headers;

	private volatile String sent;

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/v1/messages", exchange -> {
			headers = exchange.getRequestHeaders();
			sent = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
			byte[] body = reply.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(status, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	@Test
	void sendsTheReceiptWithoutAnyToolsAndReadsTheTextBlock() throws Exception {
		answer("end_turn", """
				{"items":[{"name":" Eggs ","quantity":"6"},{"name":"  ","quantity":"1"},{"name":"Rice","quantity":""}]}""");

		assertThat(claude("made-up-key").readReceipt(IMAGE))
				.containsExactly(new Ai.Food("Eggs", "6"), new Ai.Food("Rice", null));

		assertThat(headers.getFirst("x-api-key")).isEqualTo("made-up-key");
		assertThat(headers.getFirst("anthropic-version")).isEqualTo("2023-06-01");
		JsonNode request = json.readTree(sent);
		assertThat(request.path("model").asString()).isEqualTo("test-model");
		assertThat(request.has("tools")).isFalse();
		assertThat(request.path("output_config").path("format").path("type").asString()).isEqualTo("json_schema");
		JsonNode image = request.path("messages").path(0).path("content").path(0);
		assertThat(image.path("type").asString()).isEqualTo("image");
		assertThat(image.path("source").path("data").asString()).isEqualTo("/9j/AQ==");
	}

	@Test
	void limitsHowManyAndHowLong() throws Exception {
		String food = "{\"name\":\"" + "x".repeat(200) + "\",\"quantity\":\"" + "y".repeat(80) + "\"}";
		String recipe = "{\"title\":\"" + "t".repeat(200) + "\",\"ingredients\":[" + (food + ",").repeat(59) + food
				+ "],\"steps\":\"" + "s".repeat(20_000) + "\"}";
		answer("end_turn", "{\"recipes\":[" + (recipe + ",").repeat(6) + recipe + "]}");

		List<Ai.RecipeIdea> ideas = claude("made-up-key").suggestRecipes(List.of("Eggs"));

		assertThat(ideas).hasSize(5);
		assertThat(ideas.getFirst().title()).hasSize(100);
		assertThat(ideas.getFirst().steps()).hasSize(10_000);
		assertThat(ideas.getFirst().ingredients()).hasSize(40);
		assertThat(ideas.getFirst().ingredients().getFirst().name()).hasSize(100);
		assertThat(ideas.getFirst().ingredients().getFirst().quantity()).hasSize(50);
	}

	@Test
	void failsWhenClaudeDoesNotGiveAUsableAnswer() {
		for (String stopped : List.of("refusal", "max_tokens")) {
			answer(stopped, "{\"items\":[]}");
			assertThatThrownBy(() -> claude("made-up-key").readReceipt(IMAGE)).isInstanceOf(AiFailed.class);
		}
		for (String text : List.of("private words", "{}", "{\"items\":\"private words\"}")) {
			answer("end_turn", text);
			assertThatThrownBy(() -> claude("made-up-key").readReceipt(IMAGE)).isInstanceOf(AiFailed.class)
					.hasMessageNotContaining("private words");
		}
		reply = "private words";
		assertThatThrownBy(() -> claude("made-up-key").readReceipt(IMAGE)).isInstanceOf(AiFailed.class)
				.hasMessageNotContaining("private words");
		status = 500;
		assertThatThrownBy(() -> claude("made-up-key").readReceipt(IMAGE)).isInstanceOf(AiFailed.class)
				.hasMessage("Claude answered 500");
	}

	@Test
	void asksNothingWithoutAKey() {
		assertThat(claude(" ").ready()).isFalse();
		assertThatThrownBy(() -> claude(" ").suggestRecipes(List.of("Eggs"))).isInstanceOf(AiFailed.class);
		assertThat(sent).isNull();
	}

	private ClaudeAi claude(String key) {
		return new ClaudeAi("http://127.0.0.1:" + server.getAddress().getPort(), "test-model", key, json);
	}

	/** With a thinking block first, which must be passed over. */
	private void answer(String stopReason, String text) {
		reply = json.writeValueAsString(java.util.Map.of("stop_reason", stopReason, "content",
				List.of(java.util.Map.of("type", "thinking", "thinking", ""),
						java.util.Map.of("type", "text", "text", text))));
	}

}
