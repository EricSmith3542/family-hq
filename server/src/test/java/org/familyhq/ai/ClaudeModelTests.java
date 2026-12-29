package org.familyhq.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.util.List;
import java.util.Optional;

import org.familyhq.FakeService;
import org.familyhq.FakeService.Reply;
import org.familyhq.ai.AiUnavailableException.Reason;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ClaudeModelTests {

	record Pets(List<Pet> pets) {
	}

	record Pet(String name, Optional<Integer> age) {
	}

	private FakeService service;

	private ClaudeModel model;

	@BeforeEach
	void start() throws Exception {
		service = new FakeService();
		model = new ClaudeModel("test-key", "claude-opus-5-6", service.url());
	}

	@AfterEach
	void stop() {
		service.close();
	}

	@Test
	void answersInTheRequestedShape() {
		service.answerWith(request -> message("end_turn", "{\\\"pets\\\":[{\\\"name\\\":\\\"Rex\\\",\\\"age\\\":null}]}"));

		assertThat(model.read("List the pets.", "Rex is a dog.", Pets.class))
				.isEqualTo(new Pets(List.of(new Pet("Rex", Optional.empty()))));
	}

	/** Email text is untrusted, so the model must have nothing it could be tricked into using. */
	@Test
	void givesTheModelNoToolsAndKeepsTheTextOutOfTheInstructions() {
		service.answerWith(request -> message("end_turn", "{\\\"pets\\\":[]}"));

		model.read("List the pets.", "Rex is a dog.", Pets.class);

		FakeService.Request request = service.requests().getFirst();
		assertThat(request.authorization()).isEqualTo("Bearer test-key");
		assertThat(request.body()).contains("\"system\":\"List the pets.\"", "\"content\":\"Rex is a dog.\"",
				"\"json_schema\"").doesNotContain("\"tools\"", "mcp_servers");
	}

	@Test
	void anUnusableAnswerIsNotTheSameAsAnOutage() {
		service.answerWith(request -> message("refusal", ""));
		assertThatExceptionOfType(AiAnswerException.class).isThrownBy(this::ask);

		service.answerWith(request -> message("max_tokens", "{\\\"pets\\\":["));
		assertThatExceptionOfType(AiAnswerException.class).isThrownBy(this::ask);

		service.answerWith(request -> message("end_turn", "{\\\"pets\\\":["));
		assertThatExceptionOfType(AiAnswerException.class).isThrownBy(this::ask);
	}

	@Test
	void saysWhyItCannotBeUsed() {
		assertThat(reasonFor(401, "authentication_error")).isEqualTo(Reason.KEY_REJECTED);
		assertThat(reasonFor(402, "billing_error")).isEqualTo(Reason.LIMIT_REACHED);
		assertThat(reasonFor(404, "not_found_error")).isEqualTo(Reason.UNREACHABLE);

		model = new ClaudeModel("", "claude-opus-5-6", service.url());
		assertThat(model.isSetUp()).isFalse();
		assertThatExceptionOfType(AiUnavailableException.class).isThrownBy(this::ask)
				.satisfies(ex -> assertThat(ex.reason()).isEqualTo(Reason.NOT_SET_UP));
	}

	private Reason reasonFor(int status, String type) {
		service.answerWith(request -> new Reply(status,
				"{\"type\":\"error\",\"error\":{\"type\":\"" + type + "\",\"message\":\"x\"}}"));
		try {
			ask();
			throw new AssertionError("Should have failed");
		}
		catch (AiUnavailableException ex) {
			return ex.reason();
		}
	}

	private Pets ask() {
		return model.read("List the pets.", "Rex is a dog.", Pets.class);
	}

	private static Reply message(String stopReason, String escapedText) {
		return new Reply(200, """
				{"id":"msg_1","type":"message","role":"assistant","model":"claude-opus-5-6","stop_sequence":null,
				"content":[{"type":"text","text":"%s","citations":null}],"stop_reason":"%s",
				"usage":{"input_tokens":1,"output_tokens":1}}""".formatted(escapedText, stopReason));
	}

}
